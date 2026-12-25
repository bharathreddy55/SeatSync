# 🎟️ SeatSync: High-Concurrency Ticket Booking Microservices 

<p align="center">
  <img src="https://img.shields.io/badge/Spring_Boot-3.3.2-6DB33F?style=for-the-badge&logo=spring-boot&logoColor=white" />
  <img src="https://img.shields.io/badge/Spring_Cloud-2023.0.3-6DB33F?style=for-the-badge&logo=spring&logoColor=white" />
  <img src="https://img.shields.io/badge/React-19-20232A?style=for-the-badge&logo=react&logoColor=61DAFB" />
  <img src="https://img.shields.io/badge/Tailwind_CSS-v4.0-38B2AC?style=for-the-badge&logo=tailwind-css&logoColor=white" />
</p>
<p align="center">
  <img src="https://img.shields.io/badge/PostgreSQL-4169E1?style=for-the-badge&logo=postgresql&logoColor=white" />
  <img src="https://img.shields.io/badge/Redis-DC382D?style=for-the-badge&logo=redis&logoColor=white" />
  <img src="https://img.shields.io/badge/Apache_Kafka-231F20?style=for-the-badge&logo=apache-kafka&logoColor=white" />
  <img src="https://img.shields.io/badge/Docker-2496ED?style=for-the-badge&logo=docker&logoColor=white" />
</p>

## Try SeatSync as a guest

Open `/demo` on the frontend, or choose **Guest demo** on the sign-in screen. From a local checkout, run `npm ci` and `npm run dev` in `frontend`, then open [the guest demo](http://localhost:5173/demo).

Choose **Harbor Lights Concert**, set the seat count to **2**, then select **A1** and **A2**. Confirm the simulated checkout to see both seats on one reservation. The demo includes three fictional events, each with 48 seats and a mix of available, held, and booked inventory. It runs in the browser without an account, email, payment details, or backend services.

### Walkthroughs

- [Reserve two seats in one checkout](docs/demo/multi-seat-checkout.mp4)
- [Find sample events and open the seat map on mobile](docs/demo/find-sample-events.mp4)

### Screenshots from the guest demo

![SeatSync sample event catalog](docs/demo/guest-catalog.png)

<details>
<summary>Seat selection and reservation confirmation</summary>

![Two selected seats in the SeatSync venue map](docs/demo/seat-selection.png)

![Confirmed two-seat demo reservation with one reference](docs/demo/demo-confirmation.png)

</details>

---

## 💡 The Core Problem: Race Conditions in Seat Selection

In high-demand event ticketing systems (like Taylor Swift's Eras Tour or the Super Bowl), thousands of users select and buy tickets at the exact same second. If two users select the same seat, how do we guarantee that:
1. **The seat is locked for checkout for exactly 5 minutes** so only they can purchase it.
2. **Double bookings are physically impossible** at the database level.
3. **Double payments (duplicate charges) never occur** even under unstable network connections.

**SeatSync** is a production-grade full-stack microservices project built to solve these exact distributed transaction, concurrency, and idempotency challenges.

---

## 🏗️ System Architecture

```
                                  +-----------------------+
                                  |     React Client      |
                                  | (Vite + TS + TW v4)   |
                                  +-----------+-----------+
                                              |
                                              | (Port 8080)
                                              v
                                  +-----------+-----------+
                                  |   Spring Cloud        |
                                  |   API Gateway         |
                                  +-----+-----+-----+-----+
                                        |     |     |
            +---------------------------+     |     +---------------------------+
            | (Port 8081)                     | (Port 8082)                     | (Port 8083)
            v                                 v                                 v
+-----------+-----------+         +-----------+-----------+         +-----------+-----------+
|    User Service       |         |     Event Service     |         |    Booking Service    |
| (Auth, JWT, profiles) |         | (Venues, Events, Seats) |         |  (Locks, Payments)    |
+-----------+-----------+         +-----------+-----------+         +-----------+-----------+
            |                                 |                                 |
            v (Postgres)                      v (Postgres + Redis)              v (Postgres + Redis)
     [seatsync_user_db]               [seatsync_event_db]               [seatsync_booking_db]
                                                                                |
                                                                                | (Publishes Events)
                                                                                v
                                                                    +-----------+-----------+
                                                                    |     Apache Kafka      |
                                                                    +-----------+-----------+
                                                                                |
                                                                                | (Consumes Events)
                                                                                v
                                                                    +-----------+-----------+
                                                                    | Notification Service  |
                                                                    | (SMS & Email Dispatch)|
                                                                    +-----------------------+
```

---

## ⚡ Concurrency & Design Solutions Implemented

### 1. Five-minute seat holds
The event database stores one hold ID and expiry for all seats in a reservation. Inventory holds, confirms, or releases the selected set in one transaction. If a seat cannot be held, none of the selection is reserved. Checkout uses the server's deadline. Once the hold expires, seat reads report the seats as available and new reservations can replace the expired hold.

An existing database may have `HELD` seats from older versions without a hold ID or expiry. Those seats stay blocked until an operator reconciles them against historical bookings. Legacy pending bookings appear as expired and cannot be paid.

### 2. Database row locks
Inventory serializes seat transitions with a database row lock. Confirmation requires the same hold ID and an active deadline. Booking also locks its row while processing demo payment or cancellation, so those operations cannot proceed concurrently for the same booking.

Inventory and booking have separate databases. Booking commits a pending payment attempt before asking inventory to confirm the seat. A background worker resumes pending attempts after timeouts or restarts. Inventory treats confirmation of the same already booked hold as success, so the worker can finish a booking even if the original database commit failed. A definitive inventory rejection marks the attempt failed. This recovery applies to attempts created by this version.

### 3. Idempotent Payment processing
The demo `/api/payments` endpoint accepts a booking ID with an `Idempotency-Key` header. Inventory quotes the price when it holds a seat, and booking stores it in USD cents. Checkout and confirmation emails use that quote. Payment ignores the legacy browser amount field and simulates a payment without collecting card details or contacting a payment provider.
* A successful simulation is saved to the database and the booking is marked confirmed. An uncertain result returns HTTP 202 with a pending status. My Bookings refreshes that status until it changes.
* A matching retry reuses the stored attempt. A reservation has one reference, one demo payment for the sum of the saved seat prices, and one confirmation. The reservation keeps individual seat records for reporting.
* Use `POST /api/bookings/reservations` with `eventId` and one to ten distinct `seatIds` for group checkout. Confirm or cancel with the returned reservation ID. Existing seat holds remain separate reservations and can be opened individually from My Bookings. Deploy the event and booking updates together before enabling the updated frontend.
* Roll out the event service before booking so new holds return a quote. An unpaid reservation created before price snapshots must be cancelled or allowed to expire before reserving the seat again. Existing payment attempts keep their recorded amounts. Historical seats with invalid or fractional-cent prices require a price correction before they can be reserved.

### 4. Durable booking confirmations
The booking database stores a confirmation outbox entry with the customer's account email. The entry becomes eligible for publication when the booking and payment become confirmed. The publisher retries broker failures with increasing delays and removes the entry only after Kafka acknowledges it.

Confirmations use the `booking-confirmations-v1` topic. Create this topic before deployment if broker topic creation is disabled. Older messages on `booking-notifications` are not replayed automatically because they may contain placeholder recipients. Payment attempts created before the outbox was added can still recover their booking, but have no saved recipient for confirmation.

The consumer retries temporary email delivery failures. Delivery is at least once. If a process stops after Kafka or SMTP accepts a message but before its acknowledgement is recorded, the confirmation can be sent again.

### 5. Session management and silent refresh
SeatSync employs a stateless authentication architecture using JSON Web Tokens (JWT) to secure access across microservices without relying on server-side session memory:
* **Sessions:** Login creates a seven-day session with a 15-minute access token and a single-use refresh credential. PostgreSQL stores the refresh digest. The user, booking, and event services use the same Redis instance to check whether an access token's session is active.
* **Securing Requests:** The React client attaches the `Authorization: Bearer <token>` header to all outgoing API requests routed through the Spring Cloud API Gateway.
* **Refresh and revocation:** The browser sends refresh credentials in a host-only HttpOnly cookie scoped to `/api/auth`. HTTPS deployments use a Secure cookie. Each refresh consumes the previous credential. Logout ends the current session and a password reset ends all sessions for that account.
* **Cookie rollout:** Deploy the gateway, user service, and frontend together. Existing users sign in again. Serve the frontend and API on the same site or route `/api` through the frontend origin so refresh can work in browsers that block third-party cookies.

---

## 🛠️ Tech Stack & Features

* **Backend Microservices:** Java 17+, Spring Boot 3.3.2, Spring Cloud Gateway, Eureka Service Registry.
* **Database & Cache:** PostgreSQL (relational storage), Redis (caching and distributed locks), Apache Kafka (event-driven messaging).
* **Interactive React Frontend:** built with **Vite**, **TypeScript**, **Tailwind CSS v4**, and **Lucide Icons** featuring:
  * 🔐 Auto-refreshing JWT authentication loop.
  * 🗺️ Dynamic interactive seating grid (visualizing available, held, and booked seats).
  * ⏱️ Real-time checkout hold countdown timer (5:00 minutes).
  * 💳 Demo checkout with a simulated payment and per-seat booking confirmation.
  * 📊 User Booking history & Admin Organiser dashboards.

---

## 🚀 Getting Started

### Prerequisites
Make sure you have the following installed:
* **Java 17+** (fully supports JDK 21 and JDK 25)
* **Maven 3.8+**
* **Node.js 24** & **npm**
* **Docker & Docker Compose**

### Step 1: Compile the Backend
From the root workspace directory, run Maven package skipping tests to build the JARs:
```bash
mvn clean package -DskipTests
```

### Step 2: Boot Up the Infrastructure
Set `JWT_SECRET` and `INVENTORY_SIGNING_KEY` in your shell or local `.env` file before running Compose. Generate distinct base64 keys with at least 32 random bytes each. User, booking and event services share `JWT_SECRET`. Only booking and event services receive `INVENTORY_SIGNING_KEY`. Existing browser sessions must sign in again after changing `JWT_SECRET`.

For a local session in PowerShell, generate a key and run Compose from the same terminal:

```powershell
function New-SeatSyncSigningKey {
    $bytes = [byte[]]::new(32)
    $generator = [Security.Cryptography.RandomNumberGenerator]::Create()
    try { $generator.GetBytes($bytes) }
    finally { $generator.Dispose() }
    [Convert]::ToBase64String($bytes)
}
if (-not $env:JWT_SECRET) { $env:JWT_SECRET = New-SeatSyncSigningKey }
if (-not $env:INVENTORY_SIGNING_KEY) { $env:INVENTORY_SIGNING_KEY = New-SeatSyncSigningKey }
docker compose up --build
```

Compose starts PostgreSQL, Redis, Kafka, Zookeeper, and the six microservices. The script in `docker/db-init` creates the user, event, and booking databases on first startup.

Registration creates customer accounts. Provision organizers through a trusted database operator workflow and review organizer assignments created by earlier versions. Only organizers can create venues or create and retire events. Retired events disappear from listings and search, stop accepting reservations, and remain readable by ID for existing tickets. Retirement waits for any active seat holds to complete or expire. Seat status changes go directly from the booking service to the event service.

Venue creation requires a name, location, and positive whole-number capacity. Schedule new events using UTC date and time. Each event must use an existing venue and a layout of at most 100 rows, 200 columns, and 10,000 seats within its venue's capacity. Seat prices are positive USD amounts in whole cents. Requests that omit the price use the existing $100 default.

Password reset requests return the same acceptance response for any valid email address. Links expire after 15 minutes. A successful reset changes the password and invalidates all outstanding links for that account in one database transaction. Links issued before this change must be requested again.

The user service saves each reset request in a PostgreSQL outbox before acknowledging it. The publisher discards requests for unknown addresses and retries Kafka failures with increasing delays. Each publication attempt issues a fresh link, so an outage does not leave the customer with an expired link. The request stays in the outbox until Kafka acknowledges it or a newer password reset makes it obsolete.

The mail consumer retries SMTP failures while the published link is valid and skips expired links. If Kafka accepts a message but the publisher misses the acknowledgement, the customer may receive multiple emails. Completing a reset invalidates the other links for that account.

Set `SEATSYNC_FRONTEND_URL` to the browser-facing frontend origin, such as `https://app.example.com`. Use the scheme, hostname, and any non-default port. The gateway allows credentialed requests from this origin, the user service checks it on requests that set or use the session cookie, and the notification service uses it to build reset links. Local Compose defaults to `http://localhost:5173`. Production Compose requires an explicit HTTPS origin in the shell or `.env`. For Kubernetes, provision a `seatsync-frontend` ConfigMap with a `SEATSYNC_FRONTEND_URL` entry for the gateway, user, and notification deployments.

For Kubernetes, provision the separately managed Secrets `seatsync-jwt` with key `JWT_SECRET` and `seatsync-inventory-signing` with key `INVENTORY_SIGNING_KEY`.

### Step 3: Start the React Frontend
Navigate to the frontend directory, install npm packages, and start the development server:
```bash
cd frontend
npm ci
npm run dev
```
Open `http://localhost:5173` to interact with SeatSync!

---

## 🧪 Verification & Automated Testing

GitHub Actions runs Java unit and MVC tests, PostgreSQL integration tests, and the frontend lint and production build on pushes and pull requests to `main`.

Run the backend checks from the repository root:

```bash
mvn -DexcludedGroups=integration verify
mvn -pl booking-service,event-service,user-service -am -Dgroups=integration test
```

The second command requires Docker to start temporary PostgreSQL containers. The inventory tests check that a rejected group leaves no partial hold and that overlapping reservations leave only one winning group. In `frontend`, run `npm ci`, `npm run lint`, and `npm run build`.
