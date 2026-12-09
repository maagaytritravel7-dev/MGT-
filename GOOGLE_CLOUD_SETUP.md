# MG TRAVELS — Google Cloud, OAuth 2.0 & Open-Source Map Integration Guide

This document explains how to configure Google Cloud Console for **Google Drive API v3**, **Gmail API v1**, and **Google Calendar API v3** for the MG TRAVELS Android and Windows Desktop applications, and how background synchronization & free OpenStreetMap/Nominatim/OSRM services are configured.

---

## 1. Google Cloud Project Setup

1. Open [Google Cloud Console](https://console.cloud.google.com/).
2. Select project **`gen-lang-client-0970517219`** (or create/select your production project).
3. Navigate to **APIs & Services -> Library** and enable **ONLY** these APIs for Google Workspace integration:
   - **Google Drive API** (`drive.googleapis.com`)
   - **Gmail API** (`gmail.googleapis.com`)
   - **Google Calendar API** (`calendar-json.googleapis.com`)
   - *(Note: No Google Maps SDK, Google Places API, or Firebase Auth is required.)*

---

## 2. OAuth Consent Screen & Scopes

1. Go to **APIs & Services -> OAuth consent screen** (or **Google Auth Platform -> Branding / Audience / Data Access**).
2. Choose **External** (or **Internal** if using a Google Workspace organization).
3. Configure App Information:
   - **App Name:** `MG TRAVELS`
   - **User Support Email & Developer Contact Email:** Your business email address.
4. Add **ONLY** these least-privilege OAuth 2.0 scopes:
   - `https://www.googleapis.com/auth/drive.file` (App-created folders & `.xlsx` / `.pdf` / `.enc` backup files)
   - `https://www.googleapis.com/auth/gmail.send` (Sending customer/business emails via Gmail)
   - `https://www.googleapis.com/auth/calendar.events` (Creating, updating, and cancelling trip events)
5. Under **Test Users** (while in *Testing* publishing status), add the Google accounts that will sign in and test Google Workspace features.

### Production OAuth Verification Requirements
- Before switching Publishing Status from **Testing** to **In Production** for external users, Google requires:
  - A verified Privacy Policy URL and Homepage/App ownership verification.
  - Scope justification & screencast video demonstrating why `gmail.send` and `calendar.events` (sensitive scopes) are needed (`drive.file` is non-sensitive).

---

## 3. OAuth 2.0 Client IDs

### A. Android OAuth Client (`com.aistudio.mgtravels.app`)
Android uses **Google Identity Services `AuthorizationClient`** (`play-services-auth`) with incremental per-service scope requests.
1. Go to **APIs & Services -> Credentials -> Create Credentials -> OAuth client ID**.
2. Application type: **Android**.
3. Package name: `com.aistudio.mgtravels.app`
4. Obtain your debug & release **SHA-1 signing certificate fingerprint**:
   ```bash
   keytool -list -v -keystore debug.keystore -alias androiddebugkey -storepass android -keypass android
   # For production release keystore:
   keytool -list -v -keystore my-upload-key.jks -alias upload
   ```
5. Paste the **SHA-1** fingerprint and click **Create** (create separate Android OAuth Client IDs for debug and Play App Signing / release SHA-1).

### B. Windows Desktop OAuth Client (Loopback Redirect)
Windows desktop clients use OAuth 2.0 Authorization Code Flow with PKCE and a local loopback listener:
1. Go to **Credentials -> Create Credentials -> OAuth client ID**.
2. Application type: **Desktop app** (Name: `MG TRAVELS Windows Desktop`).
3. Configure **Loopback IP Redirect URIs**:
   - Standard Desktop clients automatically permit `http://127.0.0.1:<port>/callback` and `http://localhost:<port>/callback` (ephemeral dynamic port chosen at runtime).
4. Store Windows client secrets / refresh tokens encrypted with **Windows DPAPI** or Credential Locker rather than plaintext files.

---

## 4. API Restrictions & Security Hardening

- **Android Token Storage:** OAuth access tokens are encrypted via Android Keystore (`AES/GCM/NoPadding`, 256-bit key in `BackupCrypto` + `GoogleWorkspacePrefs`).
- **Incremental Authorization:** The app requests `drive.file`, `gmail.send`, and `calendar.events` individually or together from the **Google Services Hub** (`Settings -> Google Services Hub`) without requiring Firebase Auth or replacing MG TRAVELS username/password login.
- **Handling Expired/Revoked Access:** HTTP `401` automatically clears the expired token and prompts one-tap **Reconnect**; HTTP `403` displays a clear permission-revoked notice; failed operations queue offline in Room (`sync_queue`).
- **API Restrictions:** Restrict any server/client credentials in Cloud Console to only the enabled APIs and Android package + SHA-1 / Windows desktop app client.

---

## 5. Google Drive Folder Layout & Calendar Rules

### Automatically Created Google Drive Hierarchy
- `MG TRAVELS/`
  - `Booking Records/<Year>/<MonthName>/<dd-MM-yyyy.xlsx>` (updated in place via `PATCH` to prevent duplicates; includes all 16 booking columns)
  - `Backup/`
    - `Daily Backup/`
    - `Weekly Backup/`
    - `Monthly Backup/`
  - `Reports/`
  - `Booking Receipts/`

### Google Calendar Behavior
- Events are created/updated in `Asia/Kolkata` timezone (`extendedProperties.private.mgBookingId` prevents duplicates).
- Default configurable popup reminders: **1 day (1440 min)**, **12 hours (720 min)**, **2 hours (120 min)**, **30 mins**.
- Cancellation policy toggleable in **Google Services Hub**: delete event from Calendar or mark summary with `[CANCELLED]`.

---

## 6. Background Sync Architecture (Android vs Windows)

- **Android (`WorkManager`):**
  - `GoogleSyncWorker` runs periodic daily backup & pending-queue sync (`ExistingPeriodicWorkPolicy.KEEP`, `NetworkType.CONNECTED`) and immediate connected retry waves when offline edits are queued.
- **Windows Equivalent:**
  - Use a background `Timer` / isolate scheduler while the desktop app is open combined with a **Windows Task Scheduler** task (triggered on user logon / daily schedule and on network-available event) invoking the headless sync command or syncing queued SQLite records.

---

## 7. Free Open-Source Map, GPS & Routing Architecture

MG TRAVELS uses **no Google Maps SDK or Google Maps API keys**:
- **Interactive Maps:** MapLibre Native Android SDK (`org.maplibre.gl:android-sdk`) + OpenStreetMap raster tiles (`https://tile.openstreetmap.org/{z}/{x}/{y}.png`).
- **GPS Location:** Android `FusedLocationProviderClient` with runtime `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` checks and location-settings prompt fallback.
- **Address Search & Reverse Geocoding:** Configurable provider in `MapServiceConfig.nominatimBaseUrl` (default `https://nominatim.openstreetmap.org`) with rate limiting (~1 req/sec) and in-memory LRU caching.
- **Road Distance & Travel Time:** Configurable provider in `MapServiceConfig.osrmBaseUrl` (default `https://router.project-osrm.org/route/v1/driving`) with polyline route preview and offline graceful fallback.
- **Production Note:** Public Nominatim and OSRM servers have strict usage/fair-use limits. For high-volume commercial deployment, point `MapServiceConfig` URLs to self-hosted Nominatim/OSRM instances or a commercial tile/routing provider without changing app code.
