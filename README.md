# Sidus Control

A self-hosted panel that shows the state of your Linux servers and their containers.

**In development:** there is nothing to install yet.

## Tech stack

- Backend: Java 25, Spring Boot, PostgreSQL 17, Flyway
- Frontend: React, TypeScript, Vite

## Getting started (development)

You need Docker, Java 25 and the Node version in `.nvmrc`.

```bash
cp backend/.env.example backend/.env

# Terminal 1: backend (starts the database container too)
cd backend && ./mvnw spring-boot:run

# Terminal 2: frontend, on http://localhost:5173
cd frontend && npm ci && npm run dev
```

## Commands

| Where       | Command                                                       | What it does                  |
| ----------- | ------------------------------------------------------------- | ----------------------------- |
| `backend/`  | `./mvnw verify`                                               | Format check and tests        |
| `backend/`  | `./mvnw spotless:apply`                                       | Format Java                   |
| `backend/`  | `docker compose down -v`                                      | Reset the development database |
| `frontend/` | `npm run lint && npm run typecheck && npm test && npm run build` | All checks                    |
| root        | `docker build -f backend/Dockerfile .`                        | Build the image               |
| root        | `server/test/run.sh ubuntu:24.04`                             | Test the server installer     |

API docs (profile `dev` only): <http://localhost:8080/swagger-ui.html>
