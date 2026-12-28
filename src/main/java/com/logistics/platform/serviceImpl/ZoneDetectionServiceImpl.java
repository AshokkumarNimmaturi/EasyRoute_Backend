package com.logistics.platform.serviceImpl;

import com.logistics.platform.entity.PincodeLocation;
import com.logistics.platform.entity.Zone;
import com.logistics.platform.entity.ZoneType;
import com.logistics.platform.repository.RemotePincodeRepository;
import com.logistics.platform.repository.ZoneRepository;
import com.logistics.platform.service.DistanceService;
import com.logistics.platform.service.ZoneDetectionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class ZoneDetectionServiceImpl implements ZoneDetectionService {

    private final ZoneRepository zoneRepository;
    private final RemotePincodeRepository remotePincodeRepository;
    private final DistanceService distanceService;

    public ZoneDetectionServiceImpl(
            ZoneRepository zoneRepository,
            RemotePincodeRepository remotePincodeRepository) {
        this(zoneRepository, remotePincodeRepository, null);
    }

    @Autowired
    public ZoneDetectionServiceImpl(
            ZoneRepository zoneRepository,
            RemotePincodeRepository remotePincodeRepository,
            @Nullable DistanceService distanceService) {
        this.zoneRepository = zoneRepository;
        this.remotePincodeRepository = remotePincodeRepository;
        this.distanceService = distanceService;
    }

    @Override
    public ZoneType detectZone(String sourcePincode, String destinationPincode) {
        String src = sourcePincode != null ? sourcePincode.trim() : "";
        String dst = destinationPincode != null ? destinationPincode.trim() : "";

        if (!src.isEmpty() && !dst.isEmpty()) {
            if (remotePincodeRepository.existsByPincodeAndActiveTrue(src) ||
                remotePincodeRepository.existsByPincodeAndActiveTrue(dst)) {
                return ZoneType.REMOTE;
            }

            // Check if there is an explicit zone mapping
            Optional<Zone> explicitZone = zoneRepository.findBySourcePincodeAndDestinationPincode(src, dst);
            if (explicitZone.isPresent()) {
                return explicitZone.get().getZoneType();
            }

            if (src.equals(dst)) {
                return ZoneType.LOCAL;
            }

            // Accurate state comparison via India Post / cached PincodeLocation
            if (distanceService != null) {
                Optional<PincodeLocation> srcLoc = distanceService.resolvePincode(src);
                Optional<PincodeLocation> dstLoc = distanceService.resolvePincode(dst);
                if (srcLoc.isPresent() && dstLoc.isPresent()
                        && srcLoc.get().getState() != null && !srcLoc.get().getState().isBlank()
                        && dstLoc.get().getState() != null && !dstLoc.get().getState().isBlank()) {
                    return srcLoc.get().getState().equalsIgnoreCase(dstLoc.get().getState())
                            ? ZoneType.INTRASTATE
                            : ZoneType.NATIONAL;
                }
            }

            // Fallback heuristic when offline
            if (src.length() >= 2 && dst.length() >= 2 && src.substring(0, 2).equals(dst.substring(0, 2))) {
                return ZoneType.INTRASTATE;
            }
        }

        return ZoneType.NATIONAL;
    }
}
