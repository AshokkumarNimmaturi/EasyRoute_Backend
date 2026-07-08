# EasyRoute Agent Instructions

## Architecture & API Versioning Guidelines

When working on the EasyRoute codebase, please strictly adhere to the following architectural patterns:

1. **Core API (V1)**: 
   - All core transactional features (Authentication, Shipments, User Management, Fleet Registration, Rates) run on the `V1` API namespace (`/api/v1/...`).
   - The React frontend uses `import.meta.env.VITE_API_V1_URL` (configured as `http://localhost:8080/api/v1`) via the central Axios `api.js` instance for these core requests.

2. **Metadata & UI Configuration (V2)**:
   - Dynamic UI configuration (like Landing Page text, features, platform enumerations) is served by a newer controller mapping on the `V2` namespace: `V2MetadataController.java` (`/api/v2/metadata/...`).
   - The React frontend explicitly fetches these UI/Metadata endpoints using `import.meta.env.VITE_API_V2_URL` (e.g., in `Landing.jsx`).
   - DO NOT refactor V2 Metadata calls to V1, and DO NOT refactor core V1 transactional calls to V2. They operate in parallel deliberately.

3. **Styling & Theming**:
   - The frontend uses a global professional theme defined in `index.css`.
   - Avoid hardcoded HEX colors (like red/blue) for UI elements. Always use the predefined CSS variables (e.g., `var(--color-primary)`, `var(--color-primary-glow)`, `var(--text-primary)`, `var(--bg-card)`).

4. **Future Microservices (Phase 2+)**:
   - Any new standalone domains (like Payments and Notifications) should be built as independent microservices and exposed over the `V2` API namespace.
