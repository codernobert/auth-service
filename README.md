# Nova Auth Service

Centralised **Authentication Microservice** for the **NovaPay Platform**.  
Responsible for user registration, login, JWT issuance, and token validation on behalf of all other microservices.

---

## Table of Contents

- [Overview](#overview)
- [Tech Stack](#tech-stack)
- [Architecture](#architecture)
- [Project Structure](#project-structure)
- [Getting Started](#getting-started)
  - [Prerequisites](#prerequisites)
  - [Database Setup](#database-setup)
  - [Configuration](#configuration)
  - [Build & Run](#build--run)
- [API Reference](#api-reference)
  - [POST /api/auth/register](#post-apiauthregister)
  - [POST /api/auth/login](#post-apiauthlogin)
  - [POST /api/auth/validate](#post-apiauthvalidate)
  - [GET /api/auth/me](#get-apiauthme)
- [Security](#security)
- [JWT Design](#jwt-design)
- [Error Handling](#error-handling)
- [Actuator / Health Check](#actuator--health-check)
- [Postman Collection](#postman-collection)

---

## Overview

`nova-auth-service` is a **reactive**, stateless microservice built with **Spring WebFlux** and **Spring Data R2DBC**.  
It owns the `users` table and is the **single source of truth** for identity across the NovaPay platform.

Key responsibilities:

| Concern | Details |
|---------|---------|
| User registration | Validates uniqueness, hashes passwords (BCrypt), persists users |
| Authentication | Verifies credentials, issues signed JWTs |
| Token validation | Called by peer microservices — the JWT secret never leaves this service |
| Profile resolution | Returns a full user profile for a given token |

---

## Tech Stack

| Layer | Technology |
|-------|-----------|
| Language | Java 17 |
| Framework | Spring Boot 3.2 · Spring WebFlux |
| Security | Spring Security (reactive) · BCrypt |
| Persistence | Spring Data R2DBC · PostgreSQL |
| JWT | jjwt 0.11.5 (HS256) |
| Utilities | Lombok · Bean Validation (Jakarta) |
| Observability | Spring Boot Actuator |
| Build | Maven (Maven Wrapper included) |

---

## Architecture

```
┌─────────────────────────────────────────────────────┐
│                  NovaPay Platform                   │
│                                                     │
│  ┌──────────────┐      JWT       ┌───────────────┐  │
│  │  API Client  │──POST /login──▶│               │  │
│  └──────────────┘                │  nova-auth-   │  │
│                                  │   service     │  │
│  ┌──────────────┐  POST /validate│  :8081        │  │
│  │  Other Micro │───────────────▶│               │  │
│  │  services    │◀───────────────│               │  │
│  └──────────────┘  {valid:true}  └───────┬───────┘  │
│                                          │ R2DBC     │
│                                   ┌──────▼──────┐   │
│                                   │  PostgreSQL  │   │
│                                   │  wallet_db   │   │
│                                   │  (users tbl) │   │
│                                   └─────────────┘   │
└─────────────────────────────────────────────────────┘
```

---

## Project Structure

```
nova-auth-service/
├── src/main/java/com/nova/auth/
│   ├── AuthServiceApplication.java      # Entry point
│   ├── config/                          # Additional Spring config
│   ├── controller/
│   │   └── AuthController.java          # REST endpoints
│   ├── dto/
│   │   ├── LoginRequest / LoginResponse
│   │   ├── RegisterRequest / RegisterResponse
│   │   ├── TokenValidationRequest / TokenValidationResponse
│   │   └── UserProfileResponse
│   ├── exception/
│   │   ├── GlobalExceptionHandler.java
│   │   ├── InvalidCredentialsException.java
│   │   └── UserAlreadyExistsException.java
│   ├── model/
│   │   └── User.java                    # R2DBC entity (maps to `users` table)
│   ├── repository/
│   │   └── UserRepository.java          # Reactive repository
│   ├── security/
│   │   ├── JwtUtil.java                 # Token creation & verification
│   │   └── SecurityConfig.java          # WebFlux security chain
│   └── service/
│       └── AuthService.java             # Business logic
└── src/main/resources/
    └── application.properties
```

---

## Getting Started

### Prerequisites

- **Java 17+**
- **Maven 3.8+** *(or use the included `mvnw` wrapper)*
- **PostgreSQL 13+** running locally on port `5432`

### Database Setup

The service connects to an existing `wallet_db` database and owns the `users` table.  
Create the table if it does not already exist:

```sql
CREATE DATABASE wallet_db;

\c wallet_db

CREATE TABLE IF NOT EXISTS users (
    id         BIGSERIAL PRIMARY KEY,
    username   VARCHAR(50)  NOT NULL UNIQUE,
    password   VARCHAR(255) NOT NULL,
    email      VARCHAR(100) NOT NULL UNIQUE,
    first_name VARCHAR(50),
    last_name  VARCHAR(50),
    status     VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP    NOT NULL DEFAULT NOW()
);
```

### Configuration

All settings live in `src/main/resources/application.properties`:

```properties
server.port=8081

spring.r2dbc.url=r2dbc:postgresql://localhost:5432/wallet_db
spring.r2dbc.username=postgres
spring.r2dbc.password=<your_password>

# MUST match across every microservice that verifies tokens
jwt.secret=404E635266556A586E3272357538782F413F4428472B4B6250645367566B5970
jwt.expiration=86400000   # 24 hours in ms
```

> ⚠️ **Never commit real secrets.** Use environment variables or a secrets manager in production.

### Build & Run

```bash
# Using the Maven wrapper (no local Maven installation required)
./mvnw spring-boot:run          # Linux / macOS
mvnw.cmd spring-boot:run        # Windows

# Or build a JAR and run it
./mvnw clean package -DskipTests
java -jar target/nova-auth-service-1.0.0.jar
```

The service will start on **http://localhost:8081**.

---

## API Reference

Base URL: `http://localhost:8081`

All request/response bodies use `Content-Type: application/json`.

---

### POST /api/auth/register

Registers a new user account.

**Request body**

```json
{
  "username":  "johndoe",
  "email":     "johndoe@example.com",
  "password":  "SecureP@ss123",
  "firstName": "John",
  "lastName":  "Doe"
}
```

**Success — 201 Created**

```json
{
  "userId":    1,
  "username":  "johndoe",
  "email":     "johndoe@example.com",
  "firstName": "John",
  "lastName":  "Doe",
  "message":   "User registered successfully",
  "status":    "SUCCESS"
}
```

**Error — 400 Bad Request** *(username or email already exists)*

```json
{
  "message": "Username already exists",
  "status":  "FAILED"
}
```

---

### POST /api/auth/login

Authenticates a user and returns a signed JWT.

**Request body**

```json
{
  "username": "johndoe",
  "password": "SecureP@ss123"
}
```

**Success — 200 OK**

```json
{
  "token":     "<signed_jwt>",
  "username":  "johndoe",
  "email":     "johndoe@example.com",
  "userId":    1,
  "expiresIn": 86400000
}
```

**Error — 401 Unauthorized** *(invalid credentials or inactive account)*  
Empty body.

---

### POST /api/auth/validate

Validates a JWT token. Intended to be called by **other microservices**.  
The JWT secret never needs to be distributed — all validation is centralised here.

**Request body**

```json
{
  "token": "<jwt_string>"
}
```

**Valid token — 200 OK**

```json
{
  "valid":    true,
  "userId":   1,
  "username": "johndoe",
  "email":    "johndoe@example.com"
}
```

**Invalid / expired token — 401 Unauthorized**

```json
{
  "valid":  false,
  "reason": "Token is invalid or expired"
}
```

---

### GET /api/auth/me

Returns the full profile for the user identified by the supplied token.  
Useful for microservices that need to enrich audit/context data.

**Query parameter**

| Parameter | Type   | Required | Description      |
|-----------|--------|----------|------------------|
| `token`   | string | ✅        | Raw JWT string   |

**Example request**

```
GET /api/auth/me?token=<jwt_string>
```

**Success — 200 OK**

```json
{
  "userId":    1,
  "username":  "johndoe",
  "email":     "johndoe@example.com",
  "firstName": "John",
  "lastName":  "Doe",
  "status":    "ACTIVE"
}
```

**Error — 401 Unauthorized** *(invalid or expired token)*  
Empty body.

---

## Security

- All `/api/auth/**` routes are **publicly accessible** — no inbound JWT is required (the service issues them).
- CSRF, form-login, and HTTP-Basic are **disabled** (stateless REST service).
- Passwords are hashed with **BCrypt** before persistence; plain-text passwords are never stored.
- Only `ACTIVE` users can log in; inactive/blocked accounts are rejected at the repository query level.
- Actuator endpoints `/actuator/health` and `/actuator/info` are permitted; everything else is denied.

---

## JWT Design

| Claim | Value |
|-------|-------|
| `sub` | username |
| `userId` | database ID of the user |
| `iat` | issued-at timestamp |
| `exp` | issued-at + `jwt.expiration` (default 24 h) |

- Algorithm: **HS256**
- Secret: configured via `jwt.secret` (hex-encoded, minimum 256-bit recommended)
- The signing key is **only present in this service**. Other services validate tokens by calling `POST /api/auth/validate` over the internal network.

---

## Error Handling

Global exception handling is provided by `GlobalExceptionHandler`:

| Exception | HTTP Status |
|-----------|-------------|
| `UserAlreadyExistsException` | 400 Bad Request |
| `InvalidCredentialsException` | 401 Unauthorized |
| Bean validation failures | 400 Bad Request |
| Unhandled exceptions | 500 Internal Server Error |

---

## Actuator / Health Check

```
GET http://localhost:8081/actuator/health
GET http://localhost:8081/actuator/info
```

Health details include database connectivity status — useful for Docker/K8s liveness and readiness probes.

---

## Postman Collection

A ready-to-import Postman collection is included at the root of the repository:

```
nova-auth-service.postman_collection.json
```

**Import steps:**

1. Open Postman → **Import** → select the JSON file.
2. The `baseUrl` collection variable is pre-set to `http://localhost:8081`.
3. Run **Register** to create an account.
4. Run **Login** — the JWT is automatically saved to the `token` collection variable.
5. Run **Validate Token** and **Get User Profile** — they use `{{token}}` automatically.

| Request | Method | Endpoint |
|---------|--------|----------|
| Register | `POST` | `/api/auth/register` |
| Login | `POST` | `/api/auth/login` |
| Validate Token | `POST` | `/api/auth/validate` |
| Get User Profile | `GET` | `/api/auth/me?token={{token}}` |

