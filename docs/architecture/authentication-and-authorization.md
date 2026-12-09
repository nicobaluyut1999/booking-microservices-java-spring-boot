# Authentication and authorization

Authentication is delegated to **Keycloak** (OpenID Connect / OAuth 2.0). The API gateway and every service are
**OAuth 2.0 resource servers**: they accept a JWT bearer token, verify its signature against Keycloak's JSON Web Key
Set, and derive Spring Security authorities from its claims. No service stores credentials or issues tokens.

## Components

| Component | Code | Responsibility |
|---|---|---|
| Keycloak | `deployments/configs/keycloak/keycloak-realm.json` | Realm `keycloak-realm`, confidential client `booking-client-credentials`, realm role `ADMIN` |
| API gateway | [`KeycloakGatewayConfiguration`](../../src/apigateway/src/main/java/io/bookingmicroservices/apigateway/KeycloakGatewayConfiguration.java) | WebFlux security: every exchange must carry a valid JWT; the `Authorization` header is forwarded to the services |
| Services | [`KeycloakConfiguration`](../../src/buildingblocks/src/main/java/buildingblocks/keycloak/KeycloakConfiguration.java) | Servlet security: stateless, JWT required for everything except Swagger UI and `/v3/api-docs` |
| Claim mapping | `KeycloakRoleConverter`, `KeycloakScopeConverter` | Turn `realm_access.roles`, `resource_access.*.roles`, `groups`, `scope`/`scp` into `GrantedAuthority`s |
| Endpoint rules | `@PreAuthorize("hasAuthority('ADMIN')")` on controllers | Method security (`@EnableMethodSecurity`) |
| Error responses | `CustomAuthenticationEntryPoint`, `CustomProblemDetailsHandler` | RFC 7807 problem details for 401 and 403 |

## Request flow

```mermaid
sequenceDiagram
    autonumber
    participant Client
    participant KC as Keycloak
    participant GW as API gateway :8081
    participant SVC as Flight / Passenger / Booking service

    Client->>KC: POST /realms/keycloak-realm/protocol/openid-connect/token<br/>grant_type=client_credentials
    KC-->>Client: access_token (JWT, RS256)
    Client->>GW: GET /api/v1/flight/{id}<br/>Authorization: Bearer <JWT>
    GW->>KC: fetch JWK set (cached)
    GW->>GW: verify signature and expiry
    alt token missing or invalid
        GW-->>Client: 401 Unauthorized
    else token valid
        GW->>SVC: forward request with the same Authorization header
        SVC->>SVC: verify JWT, map claims to authorities
        alt lacks ADMIN authority
            SVC-->>Client: 403 Forbidden (problem details)
        else authorized
            SVC-->>Client: 200 OK
        end
    end
```

Services can also be called directly on their own ports (8082 to 8084) with the same token, which is what the
end-to-end tests and the `booking.rest` file do.

## Claim to authority mapping

`KeycloakRoleConverter` adds several authorities per role so that both `hasAuthority('ADMIN')` and `hasRole('ADMIN')` work:

| JWT claim | Example value | Authorities produced |
|---|---|---|
| `realm_access.roles` | `["ADMIN"]` | `ADMIN`, `ROLE_ADMIN`, `REALM_ADMIN` |
| `resource_access.<client>.roles` | `["writer"]` | `writer`, `ROLE_writer` |
| `groups` | `["/ops"]` | `ops`, `GROUP_ops` |
| `scope` / `scp` | `"openid profile"` | `openid`, `SCOPE_openid`, `profile`, `SCOPE_profile` |

Every REST endpoint currently requires `ADMIN`. There are no finer-grained roles yet.

## Status codes

| Situation | Status | Produced by |
|---|---|---|
| No `Authorization` header, malformed or expired token, bad signature | **401** | `CustomAuthenticationEntryPoint` (services) / Spring Security (gateway) |
| Valid token without the `ADMIN` authority | **403** | `CustomProblemDetailsHandler` maps `AccessDeniedException` |

## Getting a token locally

```bash
curl -s -X POST http://localhost:8080/realms/keycloak-realm/protocol/openid-connect/token \
  -d grant_type=client_credentials \
  -d client_id=booking-client-credentials \
  -d client_secret=secret
```

The service account of `booking-client-credentials` has the `ADMIN` realm role, so the token is accepted by every endpoint.
The client secret is a development value committed on purpose; see [security](../operations/security.md).

## Service-to-service calls

gRPC calls from the booking service to the flight and passenger services are **not authenticated**: the channels use
plaintext and no credentials, and the gRPC servers are reachable on ports 9092 and 9093. This is acceptable only on a
trusted network. Securing them (mTLS, or forwarding the caller's JWT as call credentials) is listed as open work in
[security](../operations/security.md).

## Configuration

| Property | Default | Where |
|---|---|---|
| `spring.security.oauth2.resourceserver.jwt.jwk-set-uri` | `http://localhost:8080/realms/keycloak-realm/protocol/openid-connect/certs` | gateway and each service |

Only the signature and expiry are validated (JWK set URI). The `iss` and `aud` claims are not checked; configuring
`issuer-uri` and an audience validator is recommended before any shared deployment.
