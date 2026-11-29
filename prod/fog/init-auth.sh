#!/bin/sh
set -eu

PASSWD_FILE="/mosquitto/data/passwd"
CONFIG_FILE="/mosquitto/config/mosquitto.conf"

: "${MQTT_HUB_USER:?MQTT_HUB_USER must be set}"
: "${MQTT_HUB_PASS:?MQTT_HUB_PASS must be set}"
: "${MQTT_DEVICE_USER:?MQTT_DEVICE_USER must be set}"
: "${MQTT_DEVICE_PASS:?MQTT_DEVICE_PASS must be set}"
: "${MQTT_HEALTH_USER:?MQTT_HEALTH_USER must be set}"
: "${MQTT_HEALTH_PASS:?MQTT_HEALTH_PASS must be set}"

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

exec /usr/sbin/mosquitto -c "$CONFIG_FILE"
