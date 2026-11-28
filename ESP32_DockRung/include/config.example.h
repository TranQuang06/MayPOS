#pragma once
// Copy to config_local.h and fill every empty value before building.
// This file is not provisioning: changes require a reviewed rebuild/upload.
// Use a dedicated Supabase Auth device user, never service_role, a POS JWT,
// database credentials, or credentials belonging to the payment speaker.
#define WIFI_SSID ""
#define WIFI_PASSWORD ""
#define SUPABASE_URL ""  // https://<approved-project>.supabase.co, no trailing slash
#define SUPABASE_PUBLISHABLE_KEY ""
#define DOCK_DEVICE_EMAIL ""
#define DOCK_DEVICE_PASSWORD ""
#define DOCK_ID "DOCK_01"
// Optional PEM root(s) for a reviewed certificate rotation. The default roots
// are GTS Root R1/R4 and ISRG Root X1. Never substitute an intermediate/leaf pin
// or disable verification. Headers and the resulting firmware contain secrets.
// #define SUPABASE_TLS_ROOT_CA "-----BEGIN CERTIFICATE-----\n...\n-----END CERTIFICATE-----\n"
