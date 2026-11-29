#!/usr/bin/env bash
# Generate a local Root CA and SAN-enabled server certificates for Eclipse Mosquitto
# and the Nginx web dashboard for encrypted LAN deployments (MQTTS + HTTPS).
#
# Usage:
#   ./prod/fog/generate-certs.sh [OUTPUT_DIR]
#
# Optional environment variables:
#   CERT_DAYS        Server certificate validity in days (default: 825)
#   CA_DAYS          Root CA certificate validity in days (default: 3650)
#   EXTRA_SANS       Additional SAN entries appended to server certs, e.g.
#                    "DNS:scale-hub.local,IP:192.168.1.50"

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
OUT_DIR="${1:-${SCRIPT_DIR}/certs}"
CA_DAYS="${CA_DAYS:-3650}"
CERT_DAYS="${CERT_DAYS:-825}"
EXTRA_SANS="${EXTRA_SANS:-}"

if ! command -v openssl >/dev/null 2>&1; then
    echo "ERROR: openssl is required to generate TLS certificates." >&2
    exit 1
fi

mkdir -p "$OUT_DIR"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

append_extra_sans() {
    local base_sans="$1"
    if [ -n "$EXTRA_SANS" ]; then
        printf '%s,%s' "$base_sans" "$EXTRA_SANS"
    else
        printf '%s' "$base_sans"
    fi
}

generate_ca() {
    local ca_key="${OUT_DIR}/ca.key"
    local ca_crt="${OUT_DIR}/ca.crt"
    local ca_ext="${TMP_DIR}/ca.cnf"

    cat > "$ca_ext" <<'EOF'
[req]
distinguished_name = req_dn
x509_extensions = v3_ca
prompt = no

[req_dn]
C = US
O = Smart Scale IoMT Platform
OU = Fog Security
CN = Smart Scale Local Root CA

[v3_ca]
subjectKeyIdentifier = hash
authorityKeyIdentifier = keyid:always,issuer
basicConstraints = critical, CA:true, pathlen:0
keyUsage = critical, digitalSignature, cRLSign, keyCertSign
EOF

    openssl genrsa -out "$ca_key" 4096 >/dev/null 2>&1
    openssl req -x509 -new -nodes -key "$ca_key" -sha256 -days "$CA_DAYS" \
        -config "$ca_ext" -out "$ca_crt"

    chmod 0600 "$ca_key"
    chmod 0644 "$ca_crt"
    echo "[certs] Generated Root CA: ${ca_crt}"
}

generate_server_cert() {
    local name="$1"
    local common_name="$2"
    local base_sans="$3"
    local full_sans
    full_sans="$(append_extra_sans "$base_sans")"

    local key_file="${OUT_DIR}/${name}.key"
    local crt_file="${OUT_DIR}/${name}.crt"
    local csr_file="${TMP_DIR}/${name}.csr"
    local ext_file="${TMP_DIR}/${name}.ext"

    openssl genrsa -out "$key_file" 2048 >/dev/null 2>&1
    openssl req -new -key "$key_file" \
        -subj "/C=US/O=Smart Scale IoMT Platform/OU=Services/CN=${common_name}" \
        -out "$csr_file"

    cat > "$ext_file" <<EOF
authorityKeyIdentifier=keyid,issuer
basicConstraints=CA:FALSE
keyUsage = critical, digitalSignature, keyEncipherment
extendedKeyUsage = serverAuth
subjectAltName = ${full_sans}
EOF

    openssl x509 -req -in "$csr_file" \
        -CA "${OUT_DIR}/ca.crt" -CAkey "${OUT_DIR}/ca.key" \
        -CAcreateserial -CAserial "${TMP_DIR}/ca.srl" \
        -out "$crt_file" -days "$CERT_DAYS" -sha256 \
        -extfile "$ext_file" >/dev/null 2>&1

    chmod 0600 "$key_file"
    chmod 0644 "$crt_file"
    echo "[certs] Generated ${name} certificate: ${crt_file} (SANs: ${full_sans})"
}

generate_ca
generate_server_cert "mosquitto" "mosquitto" "DNS:mosquitto,DNS:localhost,IP:127.0.0.1"
generate_server_cert "nginx" "web-dashboard" "DNS:web-dashboard,DNS:localhost,IP:127.0.0.1"

echo "[certs] Done. Certificates written to ${OUT_DIR}"
