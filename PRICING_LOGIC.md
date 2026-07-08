# EasyRoute Pricing Model & Future Roadmap

This document outlines how EasyRoute currently calculates shipment pricing, and the required steps to upgrade this logic once a real routing engine (like Google Maps API) is integrated.

## Current Pricing Algorithm (Prototype Phase)

As of now, the pricing algorithm located in `ShipmentService.java` relies on a mocked distance calculation and a tiered weight system.

### 1. Distance Calculation (MOCKED)
The system currently intercepts the pickup and drop-off cities and uses a hardcoded fallback:
- **Known Routes:** Uses a static Map (e.g., `mumbai-delhi` = 1415.0 km).
- **Unknown Routes:** Uses a pseudo-random generator based on the string length of the city names to mock a distance between 200km and 1200km.

### 2. Base Fare
Every single shipment incurs a flat base rate of **₹90**.

### 3. Weight-Tiered Rates
The cost per kilogram decreases as the total cargo weight increases, incentivizing bulk shipping:
- **0 - 9.9 kg:** ₹40.0 / kg
- **10 - 49.9 kg:** ₹25.0 / kg
- **50 - 199.9 kg:** ₹15.0 / kg
- **200+ kg:** ₹8.0 / kg

### 4. Zone Multipliers (Distance Discount)
The per-kg rate is multiplied by a distance factor:
- **Local (< 50 km):** 0.4x multiplier (60% discount)
- **Regional (< 500 km):** 0.7x multiplier (30% discount)
- **Long Haul (500+ km):** 1.0x multiplier (No discount)

### Final Formula
> `Total Estimated Cost = Base Fare + (Total Weight * (Base Rate Per Kg * Zone Multiplier))`

---

## 🚀 Roadmap: Google Maps API Integration

> [!WARNING]  
> The current distance calculation is entirely fictional for unknown routes. This **must** be replaced before production to prevent severe undercharging or overcharging.

When the **Google Maps Distance Matrix API** (or OSRM) key is acquired, the following changes must be implemented:

### 1. Backend Updates (`ShipmentService.java`)
- **Remove:** The hardcoded `Map<String, Double> routes` and the pseudo-random generator.
- **Implement:** A new `RoutingService` or `LocationService` class.
- **API Call:** When `calculateEstimate()` is called, the backend must make an HTTP GET request to the Google Maps Distance Matrix API using the exact string literals or coordinates of the pickup and drop-off locations.
- **Error Handling:** Implement a fallback mechanism (e.g., a flat high-rate failover) in case the Google Maps API is down or the quota is exceeded.

### 2. Rate Adjustments
- Once true driving distance is acquired (which accounts for winding roads and traffic routing rather than straight lines), the `Zone Multipliers` and `Base Fare` will likely need to be adjusted upwards to maintain profit margins.

### 3. Tolls & State Taxes
- Future iterations of the pricing engine should extract the `tolls` data from the Google Maps API response and pass these costs directly to the customer's total estimate.
