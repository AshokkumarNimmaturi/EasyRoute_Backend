package com.logistics.platform.serviceImpl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.logistics.platform.entity.PincodeLocation;
import com.logistics.platform.repository.PincodeLocationRepository;
import com.logistics.platform.service.DistanceService;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Resolves Indian 6-digit pincodes via Postgres cache backed by India Post + OpenStreetMap Nominatim,
 * and computes road-adjusted Haversine distance until Google Maps Distance Matrix is enabled.
 */
@Service
@RequiredArgsConstructor
public class PincodeDistanceServiceImpl implements DistanceService {

    private static final Logger log = LoggerFactory.getLogger(PincodeDistanceServiceImpl.class);
    private static final Pattern INDIAN_PINCODE = Pattern.compile("^[1-9][0-9]{5}$");
    private static final double EARTH_RADIUS_KM = 6371.0;
    private static final double ROAD_CIRCUITY_FACTOR = 1.25;

    private final PincodeLocationRepository pincodeLocationRepository;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    @Override
    public Optional<PincodeLocation> resolvePincode(String rawPincode) {
        if (rawPincode == null) {
            return Optional.empty();
        }
        String pincode = rawPincode.trim();
        if (!INDIAN_PINCODE.matcher(pincode).matches()) {
            return Optional.empty();
        }

        Optional<PincodeLocation> cached = pincodeLocationRepository.findByPincode(pincode);
        if (cached.isPresent() && cached.get().getLatitude() != null && cached.get().getLongitude() != null) {
            return cached;
        }

        String district = cached.map(PincodeLocation::getDistrict).orElse(null);
        String state = cached.map(PincodeLocation::getState).orElse(null);

        // 1. Fetch official District & State from India Post
        if (district == null || state == null) {
            String[] postal = fetchIndiaPostDistrictAndState(pincode);
            if (postal != null) {
                district = postal[0];
                state = postal[1];
            }
        }

        // 2. Fetch coordinates from OpenStreetMap Nominatim (postalcode first, then district/state fallback)
        BigDecimal[] coords = fetchNominatimByPincode(pincode);
        if (coords == null && district != null && !district.isBlank()) {
            String query = state != null && !state.isBlank()
                    ? district + ", " + state + ", India"
                    : district + ", India";
            coords = fetchNominatimByQuery(query);
        }

        if (district == null && state == null && coords == null) {
            return Optional.empty();
        }

        PincodeLocation entity = cached.orElseGet(() -> PincodeLocation.builder().pincode(pincode).build());
        if (district != null && !district.isBlank()) {
            entity.setDistrict(district);
            entity.setCity(district);
        }
        if (state != null && !state.isBlank()) {
            entity.setState(state);
        }
        if (coords != null) {
            entity.setLatitude(coords[0]);
            entity.setLongitude(coords[1]);
        }
        entity.setUpdatedAt(LocalDateTime.now());

        try {
            return Optional.of(pincodeLocationRepository.save(entity));
        } catch (Exception ex) {
            // Concurrent insert race on unique pincode — re-read saved row
            return pincodeLocationRepository.findByPincode(pincode).or(() -> Optional.of(entity));
        }
    }

    @Override
    public Optional<BigDecimal> calculateDistanceKm(String pickupPincode, String dropPincode) {
        if (pickupPincode == null || dropPincode == null) {
            return Optional.empty();
        }
        String src = pickupPincode.trim();
        String dst = dropPincode.trim();
        if (!INDIAN_PINCODE.matcher(src).matches() || !INDIAN_PINCODE.matcher(dst).matches()) {
            return Optional.empty();
        }
        if (src.equals(dst)) {
            return Optional.of(BigDecimal.valueOf(10.0));
        }

        Optional<PincodeLocation> srcLoc = resolvePincode(src);
        Optional<PincodeLocation> dstLoc = resolvePincode(dst);

        if (srcLoc.isEmpty() || dstLoc.isEmpty()) {
            return Optional.empty();
        }
        PincodeLocation from = srcLoc.get();
        PincodeLocation to = dstLoc.get();
        if (from.getLatitude() == null || from.getLongitude() == null
                || to.getLatitude() == null || to.getLongitude() == null) {
            return Optional.empty();
        }

        double straightKm = haversineKm(
                from.getLatitude().doubleValue(),
                from.getLongitude().doubleValue(),
                to.getLatitude().doubleValue(),
                to.getLongitude().doubleValue()
        );

        double roadKm = Math.max(5.0, straightKm * ROAD_CIRCUITY_FACTOR);
        return Optional.of(BigDecimal.valueOf(roadKm).setScale(1, RoundingMode.HALF_UP));
    }

    private String[] fetchIndiaPostDistrictAndState(String pincode) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.postalpincode.in/pincode/" + pincode))
                    .timeout(Duration.ofSeconds(4))
                    .header("Accept", "application/json")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return null;
            }
            JsonNode root = objectMapper.readTree(response.body());
            if (root.isArray() && !root.isEmpty()) {
                JsonNode first = root.get(0);
                if ("Success".equalsIgnoreCase(first.path("Status").asText())) {
                    JsonNode offices = first.path("PostOffice");
                    if (offices.isArray() && !offices.isEmpty()) {
                        JsonNode po = offices.get(0);
                        String district = po.path("District").asText(null);
                        String state = po.path("State").asText(null);
                        return new String[] { district, state };
                    }
                }
            }
        } catch (Exception ex) {
            log.debug("India Post lookup failed for {}: {}", pincode, ex.getMessage());
        }
        return null;
    }

    private BigDecimal[] fetchNominatimByPincode(String pincode) {
        String url = "https://nominatim.openstreetmap.org/search?postalcode="
                + pincode + "&country=India&format=json&limit=1";
        return fetchNominatimCoords(url);
    }

    private BigDecimal[] fetchNominatimByQuery(String query) {
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
        String url = "https://nominatim.openstreetmap.org/search?q=" + encoded + "&format=json&limit=1";
        return fetchNominatimCoords(url);
    }

    private BigDecimal[] fetchNominatimCoords(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(4))
                    .header("User-Agent", "EasyRoute-Logistics/1.0")
                    .header("Accept", "application/json")
                    .GET()
                    .build();

            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return null;
            }
            JsonNode root = objectMapper.readTree(response.body());
            if (root.isArray() && !root.isEmpty()) {
                JsonNode hit = root.get(0);
                String latStr = hit.path("lat").asText(null);
                String lonStr = hit.path("lon").asText(null);
                if (latStr != null && lonStr != null) {
                    return new BigDecimal[] {
                            new BigDecimal(latStr).setScale(6, RoundingMode.HALF_UP),
                            new BigDecimal(lonStr).setScale(6, RoundingMode.HALF_UP)
                    };
                }
            }
        } catch (Exception ex) {
            log.debug("Nominatim lookup failed ({}): {}", url, ex.getMessage());
        }
        return null;
    }

    private double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        double c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
        return EARTH_RADIUS_KM * c;
    }
}
