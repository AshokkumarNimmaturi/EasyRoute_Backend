# Microservices Architecture Integration Plan

Transitioning from a single, monolithic backend to a Microservices architecture is a major step. It makes the system highly scalable but introduces complexity. Since your goal is to learn why we use these technologies, this plan is structured as a learning journey.

We will build the Notification Service as our first independent microservice.

## The Technologies & Why We Need Them

### Service Registry (Eureka Server)
- **What it is:** A dynamic address book.
- **Why:** In microservices, IP addresses and ports change frequently. Instead of hardcoding URLs (e.g., http://localhost:8080/api/notifications), services register themselves with Eureka by name (e.g., NOTIFICATION-SERVICE). Other services ask Eureka, "Where is the Notification Service right now?" to find it.

### API Gateway (Spring Cloud Gateway)
- **What it is:** The single front door to your backend.
- **Why:** Your React frontend shouldn't need to know that there are 5 different backend servers running on 5 different ports. It just talks to the Gateway (e.g., port 8080). The Gateway looks at the URL (e.g., `/api/notifications/**`) and routes the traffic to the correct underlying microservice. It also handles global security/CORS.

### Message Broker (RabbitMQ)
- **What it is:** A post office for asynchronous (background) communication.
- **Why:** Sending an email or SMS takes time (1-3 seconds). If the Core Service sends an email synchronously while a user registers, the user has to wait. With RabbitMQ, the Core Service instantly drops a message saying "Send Email to user@test.com" into a queue and returns a fast response to the user. The Notification Service picks up the message from the queue and sends the email in the background.

### Feign Client (OpenFeign)
- **What it is:** A tool for synchronous communication.
- **Why:** Sometimes services need data immediately and cannot wait for a background queue. Feign makes calling another microservice look exactly like calling a local Java method, automatically handling the HTTP request and Eureka lookup.

### Circuit Breaker (Resilience4j)
- **What it is:** A safety switch.
- **Why:** If the Notification Service crashes, we don't want the Core Service to crash while waiting for a response (cascading failure). The Circuit Breaker detects the failure, "trips" the circuit, and immediately returns a default fallback response to keep the main app alive.

### Logging (SLF4J / Logback)
- **Why:** When requests travel across 3 different servers (Gateway -> Core -> Notification), debugging is a nightmare. SLF4J (with Spring Cloud Sleuth/Micrometer) adds unique trace IDs to logs so you can follow a single request across all microservices.

---

## Phased Implementation Strategy

To ensure you learn effectively and we don't break the existing application, we will execute this in phases:

### Phase 1: Infrastructure Setup (The Backbone)
1. Generate a new Spring Boot project: `eureka-server` (Port 8761).
2. Generate a new Spring Boot project: `api-gateway` (Port 8080).
3. Configure the Gateway to route traffic to our existing `EasyRoute_Backend` (which will now run on a hidden port like 8081).

### Phase 2: Core Service Refactoring
1. Add the Eureka Client dependency to `EasyRoute_Backend`.
2. Update its `application.yml` so it registers itself with Eureka on startup.
3. Test that the React frontend can still function perfectly by pointing it to the new API Gateway.

### Phase 3: The Notification Service, RabbitMQ & Admin UI
1. Generate a new Spring Boot project: `notification-service`.
2. Install and configure RabbitMQ on your local machine (or via Docker).
3. Write a producer in `EasyRoute_Backend` that sends an event (e.g., `SHIPMENT_CREATED_EVENT`) to RabbitMQ.
4. Write a listener in `notification-service` that consumes the event and uses JavaMailSender to send an actual email.
5. **Backend Configuration API**: Expose an endpoint in the Notification Service (e.g., `GET /api/v1/notifications/config` and `PUT /api/v1/notifications/config`) to allow admins to fetch and update notification settings (e.g., toggle ON/OFF, set frequency caps).
6. **React Admin Dashboard Integration**: Build a new tab/view in `AdminDashboard.jsx` for "Notification Settings".
7. **UI Controls**: 
   - Master Toggle Switches: Turn completely ON/OFF specific notification channels (Email, WhatsApp).
   - Frequency Settings: Selectors for how often bulk/batch notifications are sent (e.g., Real-time, Hourly, Daily Digest).
   - Template Management (Optional): Allow admins to view/edit the text templates for common notifications.
8. **Integration**: Connect the React UI to the new `v1` configuration API via the API Gateway.

### Phase 4: Feign & Circuit Breaker Integration
1. We will create a scenario where the Core Service needs to ask the Notification Service for data synchronously (e.g., "Get User Notification Preferences").
2. Implement OpenFeign to make the call.
3. Wrap the call in a Resilience4j Circuit Breaker with a fallback method to handle downtime gracefully.

---

## Admin Control & UI Strategy

A crucial requirement for the Notification Service is **Full Admin Control**. The service must not run entirely autonomously without oversight. We will build a dedicated UI in the React Admin Dashboard that acts as the "Command Center" for the Notification Service.

This UI will allow the admin to:
- **Global Kill Switches**: Instantly stop all outbound Emails or WhatsApp messages if an issue occurs (e.g., to prevent spamming users during a bug).
- **Frequency Throttling**: Configure whether certain non-critical notifications should be grouped and sent as a "Daily Digest" rather than in real-time.
- **Service Health Monitoring**: Visually see if the Notification Service is UP and connected to RabbitMQ.

---

## API Versioning Strategy

Since we already have versioning (`/api/v1` and `/api/v2`) set up in the current monolith, here is exactly how we handle it with the new API Gateway:

The API Gateway is incredibly smart. We will configure it to look at the URL path to decide which microservice gets the request:

1. **For existing traffic:** We will tell the Gateway to route ALL `/api/v1/**` and `/api/v2/**` traffic straight to the existing `EasyRoute_Backend` (which will become our "Core Service"). This ensures nothing breaks.
2. **For the new Notification Service:** We will create a fresh `v1` API for it (e.g., `/api/v1/notifications`). We will add a specific rule in the API Gateway that says: "If the path exactly matches `/api/v1/notifications/**`, route it to the Notification Service instead of the Core Service."

This means the React frontend won't even know there are two different services! It will keep calling `localhost:8080/api/v1/...` exactly like it does now, and the Gateway will act like a traffic cop directing the requests perfectly.

For the new Notification Service endpoints we build, we will start fresh with `v1`. The existing `v1` and `v2` APIs in the Core Service will remain exactly as they are.
