package com.logistics.platform.config;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.CommandLineRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.logistics.platform.entity.Role;
import com.logistics.platform.entity.User;
import com.logistics.platform.repository.UserRepository;

import java.util.List;

import org.springframework.lang.NonNull;

@Component
public class DataSeeder implements CommandLineRunner {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Override
    public void run(@NonNull String... args) throws Exception {
        seedAdminUser();
        backfillMissingUserCodes();
        seedUserRateCards();
        seedCouriersAndRateCards();
        seedLandingPageData();
        seedVersionControlInfo();
        seedTruckTypesMetadata();
    }

    private void backfillMissingUserCodes() {
        List<User> users = userRepository.findAll();
        boolean updatedAny = false;
        for (User user : users) {
            if (user.getUserCode() == null || user.getUserCode().isBlank()) {
                String code;
                do {
                    code = User.generateUserCode();
                } while (userRepository.existsByUserCode(code));
                user.setUserCode(code);
                userRepository.save(user);
                updatedAny = true;
            }
        }
        if (updatedAny) {
            System.out.println("DataSeeder: Backfilled unique Platform User IDs (userCode) for existing users.");
        }
    }

    @Autowired
    private com.logistics.platform.repository.UserRateCardRepository userRateCardRepository;
    
    @Autowired
    private com.logistics.platform.repository.UiMetadataRepository uiMetadataRepository;

    private void seedLandingPageData() {
        if (uiMetadataRepository.findByCategory("LANDING_PAGE_DATA").isEmpty()) {
            System.out.println("DataSeeder: Seeding Landing Page Metadata...");
            String jsonPayload = """
                {
                  "hero": {
                    "badge": "Next-Gen Smart Logistics",
                    "title": "Consolidate Freight. <br/><span class=\\"gradient-text\\">Cut Shipping Costs.</span>",
                    "subtitle": "EasyRoute connects corporate shippers with pre-verified logistics carriers. We pool smaller consignments along matching routes, optimizing empty carriage spaces to cut shipping costs by up to 40%."
                  },
                  "features": {
                    "heading": "Why Choose EasyRoute?",
                    "subheading": "Our unified digital registry eliminates brokerage margins. Get direct carrier pairing with full workflow status transparency.",
                    "list": [
                      {
                        "title": "Smart Load Consolidation",
                        "description": "Our system matches smaller bookings going to identical sorting hubs. Consolidate your cargo onto a shared driver run to pay fraction rates.",
                        "icon": "LayerGroup"
                      },
                      {
                        "title": "100% Pre-Verified Carriers",
                        "description": "Vehicles must upload active registration certificates, commercial driver licenses, and cargo liability policies.",
                        "icon": "ShieldAlt"
                      },
                      {
                        "title": "End-to-End Tracking",
                        "description": "From dispatch confirmation to pickup partner handovers and final gate delivery, every waypoint updates live in the dashboard.",
                        "icon": "LocationArrow"
                      }
                    ]
                  },
                  "fleet": {
                    "heading": "Flexible Verified Carrier Fleet",
                    "subheading": "We register a wide array of transporter vehicles configured for specific transit routes. This allows shippers to scale capacity on-demand.",
                    "list": [
                      { "title": "Light Commercial Vehicles (LCVs):", "desc": "Max 1.5 - 3.5 Tons (Intra-city deliveries)" },
                      { "title": "Medium Duty Trucks (MDTs):", "desc": "Max 5 - 12 Tons (Inter-city hubs)" },
                      { "title": "Heavy Duty Freighters:", "desc": "Up to 25 Tons (Long-haul highway routes)" },
                      { "title": "Refrigerated Cargo Units:", "desc": "Climate control for perishables" }
                    ]
                  },
                  "stats": {
                    "heading": "Engineered for Performance",
                    "subheading": "We hold our pickup partners and driver networks to high service agreements.",
                    "list": [
                      { "value": "99.8%", "label": "On-Time Dispatch Rate", "desc": "Routes map instantly to active available haulers, meaning minimal processing delay in hubs.", "icon": "TachometerAlt" },
                      { "value": "100%", "label": "Verified Documentation", "desc": "Mandatory background verification checks for every driver profile and carrier insurance record.", "icon": "ShieldAlt" },
                      { "value": "50+", "label": "Consolidation Hubs", "desc": "Strategically mapped pickup sorting points across major commercial corridors.", "icon": "MapMarkerAlt" }
                    ]
                  }
                }
                """;
            
            com.logistics.platform.entity.UiMetadata metadata = com.logistics.platform.entity.UiMetadata.builder()
                .category("LANDING_PAGE_DATA")
                .value(jsonPayload)
                .build();
            uiMetadataRepository.save(metadata);
        }
    }

    private void seedVersionControlInfo() {
        if (uiMetadataRepository.findByCategory("VERSION_CONTROL_INFO").isEmpty()) {
            System.out.println("DataSeeder: Seeding Version Control Metadata...");
            String jsonPayload = """
                {
                  "title": "Understanding Version Control",
                  "description": "Version control ensures that mobile client installations (like Android and iOS apps) seamlessly integrate with the correct API schemas. Since mobile apps cannot be instantly updated across all users' devices, maintaining backward-compatible API versions (like V1 and V2) is critical. This matrix allows administrators to mandate forced upgrades for deprecated versions and route legacy traffic correctly, preventing broken features in older app installations."
                }
                """;
            com.logistics.platform.entity.UiMetadata metadata = com.logistics.platform.entity.UiMetadata.builder()
                .category("VERSION_CONTROL_INFO")
                .value(jsonPayload)
                .build();
            uiMetadataRepository.save(metadata);
        }
    }

    private void seedTruckTypesMetadata() {
        if (uiMetadataRepository.findByCategory("TRUCK_TYPES").isEmpty()) {
            System.out.println("DataSeeder: Seeding Truck Types Metadata...");
            String jsonPayload = """
                ["MINI", "MEDIUM", "LARGE", "HEAVY", "TWO_WHEELER"]
                """.trim();
            com.logistics.platform.entity.UiMetadata metadata = com.logistics.platform.entity.UiMetadata.builder()
                .category("TRUCK_TYPES")
                .value(jsonPayload)
                .build();
            uiMetadataRepository.save(metadata);
        }
    }

    private void seedUserRateCards() {
        if (userRateCardRepository.count() > 0) return;

        System.out.println("DataSeeder: Seeding default User Rate Cards...");

        java.util.List<com.logistics.platform.entity.UserRateCard> defaultCards = new java.util.ArrayList<>();

        // Default Admin Margin (e.g. 15% commission)
        defaultCards.add(com.logistics.platform.entity.UserRateCard.builder()
                .targetRole(com.logistics.platform.entity.Role.ROLE_ADMIN)
                .name("Global Platform Margin")
                .commissionPercentage(java.math.BigDecimal.valueOf(15.0))
                .active(true)
                .build());

        // Default Driver Pay (e.g. 50% commission, or per km rate. Let's do 50% for simplicity, plus base pay)
        defaultCards.add(com.logistics.platform.entity.UserRateCard.builder()
                .targetRole(com.logistics.platform.entity.Role.ROLE_DRIVER)
                .name("Global Driver Pay")
                .baseFare(java.math.BigDecimal.valueOf(100.0))
                .commissionPercentage(java.math.BigDecimal.valueOf(50.0))
                .active(true)
                .build());

        // Default Pickup Partner (e.g. fixed fee of 50 per parcel)
        defaultCards.add(com.logistics.platform.entity.UserRateCard.builder()
                .targetRole(com.logistics.platform.entity.Role.ROLE_PICKUP)
                .name("Global Pickup Partner Fee")
                .fixedFee(java.math.BigDecimal.valueOf(50.0))
                .active(true)
                .build());

        // Default Customer (e.g. loyalty discount base fare reduction, or just standard 0% commission)
        defaultCards.add(com.logistics.platform.entity.UserRateCard.builder()
                .targetRole(com.logistics.platform.entity.Role.ROLE_CUSTOMER)
                .name("Global Customer Plan")
                .baseFare(java.math.BigDecimal.valueOf(0.0))
                .commissionPercentage(java.math.BigDecimal.valueOf(0.0))
                .fixedFee(java.math.BigDecimal.valueOf(0.0))
                .active(true)
                .build());

        userRateCardRepository.saveAll(defaultCards);
    }

    private void seedAdminUser() {
        String adminEmail = "admin@easyroute.com";
        if (!userRepository.existsByEmail(adminEmail)) {
            System.out.println("DataSeeder: Seeding default super administrator user...");
            User admin = User.builder()
                    .name("Super Admin")
                    .email(adminEmail)
                    .password(passwordEncoder.encode("admin123"))
                    .phone("1000000000")
                    .role(Role.ROLE_ADMIN)
                    .isActive(true)
                    .emailVerified(true)
                    .build();
            userRepository.save(admin);
            System.out.println("DataSeeder: Default administrator account seeded successfully!");
            System.out.println("  - Email: " + adminEmail);
            System.out.println("  - Password: admin123");
        } else {
            System.out.println("DataSeeder: Admin user already exists. Skipping seeding.");
        }
    }

    @Autowired
    private com.logistics.platform.repository.CourierRepository courierRepository;

    @Autowired
    private com.logistics.platform.repository.RateCardRepository rateCardRepository;

    private void seedCouriersAndRateCards() {
        if (courierRepository.count() > 0) return;

        System.out.println("DataSeeder: Seeding couriers and rate cards...");
        
        com.logistics.platform.entity.Courier delhivery = com.logistics.platform.entity.Courier.builder()
                .name("Delhivery")
                .active(true)
                .priority(1)
                .deliverySuccessRate(java.math.BigDecimal.valueOf(92.5))
                .avgDeliveryDays(3)
                .rtoPercentage(java.math.BigDecimal.valueOf(15.0))
                .build();
                
        com.logistics.platform.entity.Courier xpressbees = com.logistics.platform.entity.Courier.builder()
                .name("Xpressbees")
                .active(true)
                .priority(2)
                .deliverySuccessRate(java.math.BigDecimal.valueOf(88.0))
                .avgDeliveryDays(4)
                .rtoPercentage(java.math.BigDecimal.valueOf(18.0))
                .build();
                
        courierRepository.saveAll(java.util.List.of(delhivery, xpressbees));

        java.util.List<com.logistics.platform.entity.RateCard> cards = new java.util.ArrayList<>();
        
        // Delhivery Local
        cards.add(com.logistics.platform.entity.RateCard.builder()
                .courier(delhivery)
                .zoneType(com.logistics.platform.entity.ZoneType.LOCAL)
                .weightFrom(java.math.BigDecimal.ZERO)
                .weightTo(java.math.BigDecimal.valueOf(500))
                .basePrice(java.math.BigDecimal.valueOf(45))
                .additionalWeightPrice(java.math.BigDecimal.valueOf(45))
                .codFixedFee(java.math.BigDecimal.valueOf(40))
                .codPercentage(java.math.BigDecimal.valueOf(1.5))
                .fuelPercentage(java.math.BigDecimal.valueOf(10))
                .gstPercentage(java.math.BigDecimal.valueOf(18))
                .active(true)
                .build());

        // Delhivery National
        cards.add(com.logistics.platform.entity.RateCard.builder()
                .courier(delhivery)
                .zoneType(com.logistics.platform.entity.ZoneType.NATIONAL)
                .weightFrom(java.math.BigDecimal.ZERO)
                .weightTo(java.math.BigDecimal.valueOf(500))
                .basePrice(java.math.BigDecimal.valueOf(75))
                .additionalWeightPrice(java.math.BigDecimal.valueOf(75))
                .codFixedFee(java.math.BigDecimal.valueOf(40))
                .codPercentage(java.math.BigDecimal.valueOf(1.5))
                .fuelPercentage(java.math.BigDecimal.valueOf(10))
                .gstPercentage(java.math.BigDecimal.valueOf(18))
                .active(true)
                .build());

        // Xpressbees Local
        cards.add(com.logistics.platform.entity.RateCard.builder()
                .courier(xpressbees)
                .zoneType(com.logistics.platform.entity.ZoneType.LOCAL)
                .weightFrom(java.math.BigDecimal.ZERO)
                .weightTo(java.math.BigDecimal.valueOf(500))
                .basePrice(java.math.BigDecimal.valueOf(35))
                .additionalWeightPrice(java.math.BigDecimal.valueOf(35))
                .codFixedFee(java.math.BigDecimal.valueOf(30))
                .codPercentage(java.math.BigDecimal.valueOf(1.8))
                .fuelPercentage(java.math.BigDecimal.valueOf(12))
                .gstPercentage(java.math.BigDecimal.valueOf(18))
                .active(true)
                .build());
                
        // Xpressbees National
        cards.add(com.logistics.platform.entity.RateCard.builder()
                .courier(xpressbees)
                .zoneType(com.logistics.platform.entity.ZoneType.NATIONAL)
                .weightFrom(java.math.BigDecimal.ZERO)
                .weightTo(java.math.BigDecimal.valueOf(500))
                .basePrice(java.math.BigDecimal.valueOf(65))
                .additionalWeightPrice(java.math.BigDecimal.valueOf(65))
                .codFixedFee(java.math.BigDecimal.valueOf(30))
                .codPercentage(java.math.BigDecimal.valueOf(1.8))
                .fuelPercentage(java.math.BigDecimal.valueOf(12))
                .gstPercentage(java.math.BigDecimal.valueOf(18))
                .active(true)
                .build());

        rateCardRepository.saveAll(cards);
    }
}
