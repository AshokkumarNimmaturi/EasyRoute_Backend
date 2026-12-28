package com.logistics.platform;

import com.logistics.platform.entity.PincodeLocation;
import com.logistics.platform.entity.ZoneType;
import com.logistics.platform.repository.PincodeLocationRepository;
import com.logistics.platform.repository.RemotePincodeRepository;
import com.logistics.platform.repository.ZoneRepository;
import com.logistics.platform.serviceImpl.PincodeDistanceServiceImpl;
import com.logistics.platform.serviceImpl.ZoneDetectionServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PincodeDistanceServiceTests {

    @Mock
    private PincodeLocationRepository pincodeLocationRepository;
    @Mock
    private ZoneRepository zoneRepository;
    @Mock
    private RemotePincodeRepository remotePincodeRepository;

    @Test
    void calculatesRoadAdjustedDistanceBetweenCachedIndianPincodes() {
        PincodeLocation blr = PincodeLocation.builder()
                .pincode("560001")
                .city("Bengaluru")
                .district("Bengaluru")
                .state("Karnataka")
                .latitude(new BigDecimal("12.971600"))
                .longitude(new BigDecimal("77.594600"))
                .build();
        PincodeLocation bom = PincodeLocation.builder()
                .pincode("400001")
                .city("Mumbai")
                .district("Mumbai")
                .state("Maharashtra")
                .latitude(new BigDecimal("18.938800"))
                .longitude(new BigDecimal("72.835400"))
                .build();

        when(pincodeLocationRepository.findByPincode("560001")).thenReturn(Optional.of(blr));
        when(pincodeLocationRepository.findByPincode("400001")).thenReturn(Optional.of(bom));

        PincodeDistanceServiceImpl service = new PincodeDistanceServiceImpl(pincodeLocationRepository);
        Optional<BigDecimal> distance = service.calculateDistanceKm("560001", "400001");

        assertTrue(distance.isPresent());
        // Straight line ~842 km * 1.25 road factor ~= 1052.5 km
        assertTrue(distance.get().doubleValue() > 950.0 && distance.get().doubleValue() < 1150.0);
    }

    @Test
    void detectsIntrastateAndNationalFromResolvedPincodeStates() {
        PincodeLocation hyd = PincodeLocation.builder()
                .pincode("500001").state("Telangana")
                .latitude(new BigDecimal("17.385000")).longitude(new BigDecimal("78.486700")).build();
        PincodeLocation wgl = PincodeLocation.builder()
                .pincode("506002").state("Telangana")
                .latitude(new BigDecimal("17.977500")).longitude(new BigDecimal("79.602100")).build();
        PincodeLocation vja = PincodeLocation.builder()
                .pincode("520001").state("Andhra Pradesh")
                .latitude(new BigDecimal("16.506200")).longitude(new BigDecimal("80.648000")).build();

        when(pincodeLocationRepository.findByPincode("500001")).thenReturn(Optional.of(hyd));
        when(pincodeLocationRepository.findByPincode("506002")).thenReturn(Optional.of(wgl));
        when(pincodeLocationRepository.findByPincode("520001")).thenReturn(Optional.of(vja));

        PincodeDistanceServiceImpl distanceService = new PincodeDistanceServiceImpl(pincodeLocationRepository);
        ZoneDetectionServiceImpl zoneService = new ZoneDetectionServiceImpl(
                zoneRepository, remotePincodeRepository, distanceService);

        assertEquals(ZoneType.LOCAL, zoneService.detectZone("506002", "506002"));
        assertEquals(ZoneType.INTRASTATE, zoneService.detectZone("500001", "506002"));
        assertEquals(ZoneType.NATIONAL, zoneService.detectZone("506002", "520001"));
    }
}
