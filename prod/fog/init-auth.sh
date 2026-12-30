#!/bin/sh
set -eu

PASSWD_FILE="/mosquitto/data/passwd"
BASE_CONFIG_FILE="/mosquitto/config/mosquitto.conf"
RUNTIME_CONFIG_FILE="/tmp/mosquitto.runtime.conf"
TLS_CA_FILE="/mosquitto/certs/ca.crt"
TLS_CERT_FILE="/mosquitto/certs/mosquitto.crt"
TLS_KEY_FILE="/mosquitto/certs/mosquitto.key"

file_env() {
    var="$1"
    file_var="${var}_FILE"
    eval "val=\${$var:-}"
    eval "file_val=\${$file_var:-}"
    if [ -n "$val" ] && [ -n "$file_val" ]; then
        echo "[init-auth] ERROR: both $var and $file_var are set (mutually exclusive)." >&2
        exit 1
    fi
    if [ -n "$file_val" ]; then
        if [ ! -f "$file_val" ]; then
            echo "[init-auth] ERROR: secret file $file_val for $file_var does not exist." >&2
            exit 1
        fi
        val="$(cat "$file_val")"
        export "$var=$val"
    fi
}

file_env MQTT_HUB_PASS
file_env MQTT_DEVICE_PASS
file_env MQTT_HEALTH_PASS

: "${MQTT_HUB_USER:?MQTT_HUB_USER must be set}"
: "${MQTT_HUB_PASS:?MQTT_HUB_PASS or MQTT_HUB_PASS_FILE must be set}"
: "${MQTT_DEVICE_USER:?MQTT_DEVICE_USER must be set}"
: "${MQTT_DEVICE_PASS:?MQTT_DEVICE_PASS or MQTT_DEVICE_PASS_FILE must be set}"
: "${MQTT_HEALTH_USER:?MQTT_HEALTH_USER must be set}"
: "${MQTT_HEALTH_PASS:?MQTT_HEALTH_PASS or MQTT_HEALTH_PASS_FILE must be set}"

mkdir -p /mosquitto/data

# Provision password file from environment variables on container start
rm -f "$PASSWD_FILE"
mosquitto_passwd -b -c "$PASSWD_FILE" "$MQTT_HUB_USER" "$MQTT_HUB_PASS"
mosquitto_passwd -b "$PASSWD_FILE" "$MQTT_DEVICE_USER" "$MQTT_DEVICE_PASS"
mosquitto_passwd -b "$PASSWD_FILE" "$MQTT_HEALTH_USER" "$MQTT_HEALTH_PASS"

chmod 0600 "$PASSWD_FILE"
if [ "$(id -u)" -eq 0 ]; then
    chown mosquitto:mosquitto "$PASSWD_FILE" /mosquitto/data
fi

# Generate runtime Mosquitto configuration from the base file
cp "$BASE_CONFIG_FILE" "$RUNTIME_CONFIG_FILE"

if [ "${MQTT_TLS_ENABLED:-false}" = "true" ]; then
    if [ -f "$TLS_CERT_FILE" ] && [ -f "$TLS_KEY_FILE" ] && [ -f "$TLS_CA_FILE" ]; then
        cat >> "$RUNTIME_CONFIG_FILE" <<EOF

# Optional MQTTS/TLS 1.3 listener (enabled via MQTT_TLS_ENABLED=true)
listener 8883
protocol mqtt
cafile ${TLS_CA_FILE}
certfile ${TLS_CERT_FILE}
keyfile ${TLS_KEY_FILE}
tls_version tlsv1.3
EOF
        echo "[init-auth] Enabled MQTTS TLS 1.3 listener on port 8883."
    else
        echo "[init-auth] WARNING: MQTT_TLS_ENABLED=true but TLS certs were not found under /mosquitto/certs; starting TCP listener on port 1883 only." >&2
    fi
fi

exec /usr/sbin/mosquitto -c "$RUNTIME_CONFIG_FILE"
