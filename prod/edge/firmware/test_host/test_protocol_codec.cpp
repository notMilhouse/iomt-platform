#include <cmath>
#include <cstdlib>
#include <iostream>
#include <string>
#include <vector>

#include "protocol_codec.hpp"

namespace {

int g_failures = 0;

void expect_true(bool cond, const char* expr, int line) {
    if (!cond) {
        std::cerr << "FAIL line " << line << ": " << expr << "\n";
        ++g_failures;
    }
}

#define EXPECT_TRUE(x) expect_true((x), #x, __LINE__)

void test_topic_builders() {
    EXPECT_TRUE(
        smartscale::topic_unprofiled(smartscale::ProtocolMode::kSmartScaleV1, "esp32s3-scale-01") ==
        "smartscale/v1/devices/esp32s3-scale-01/measurements/unprofiled");
    EXPECT_TRUE(
        smartscale::topic_profiled(smartscale::ProtocolMode::kSmartScaleV1, "esp32s3-scale-01") ==
        "smartscale/v1/devices/esp32s3-scale-01/measurements/profiled");
    EXPECT_TRUE(
        smartscale::topic_failed(smartscale::ProtocolMode::kSmartScaleV1, "esp32s3-scale-01") ==
        "smartscale/v1/devices/esp32s3-scale-01/measurements/failed");
    EXPECT_TRUE(
        smartscale::topic_status(smartscale::ProtocolMode::kSmartScaleV1, "esp32s3-scale-01") ==
        "smartscale/v1/devices/esp32s3-scale-01/status");

    EXPECT_TRUE(
        smartscale::topic_unprofiled(smartscale::ProtocolMode::kIomtV1, "esp32s3-scale-01", "home-main") ==
        "iomt/v1/clusters/home-main/modules/esp32s3-scale-01/telemetry/unprofiled");
    EXPECT_TRUE(
        smartscale::topic_profiled(smartscale::ProtocolMode::kIomtV1, "esp32s3-scale-01", "home-main") ==
        "iomt/v1/clusters/home-main/modules/esp32s3-scale-01/telemetry/profiled");
    EXPECT_TRUE(
        smartscale::topic_status(smartscale::ProtocolMode::kIomtV1, "esp32s3-scale-01", "home-main") ==
        "iomt/v1/clusters/home-main/modules/esp32s3-scale-01/status");
}

void test_json_serialization() {
    smartscale::UnprofiledPayload payload;
    payload.correlation_id = "corr-123";
    payload.device_id = "esp32s3-scale-01";
    payload.cluster_id = "home-main";
    payload.attempt = 2;
    payload.weight_kg = 78.65;
    payload.measured_at_iso = "2026-11-29T00:15:30Z";
    payload.model_version = "espdl:mfn_s8:v1";
    payload.embedding = {0.6f, 0.8f};

    std::string v1 = smartscale::serialize_unprofiled(smartscale::ProtocolMode::kSmartScaleV1, payload);
    EXPECT_TRUE(v1.find("\"schemaVersion\":\"1.0\"") != std::string::npos);
    EXPECT_TRUE(v1.find("\"correlationId\":\"corr-123\"") != std::string::npos);
    EXPECT_TRUE(v1.find("\"deviceId\":\"esp32s3-scale-01\"") != std::string::npos);
    EXPECT_TRUE(v1.find("\"weightKg\":78.65") != std::string::npos);
    EXPECT_TRUE(v1.find("\"modelVersion\":\"espdl:mfn_s8:v1\"") != std::string::npos);

    std::string v2 = smartscale::serialize_unprofiled(smartscale::ProtocolMode::kIomtV1, payload);
    EXPECT_TRUE(v2.find("\"schemaVersion\":\"2.0\"") != std::string::npos);
    EXPECT_TRUE(v2.find("\"clusterId\":\"home-main\"") != std::string::npos);
    EXPECT_TRUE(v2.find("\"moduleId\":\"esp32s3-scale-01\"") != std::string::npos);
    EXPECT_TRUE(v2.find("\"modality\":\"face_embedding\"") != std::string::npos);
    EXPECT_TRUE(v2.find("\"WEIGHT_KG\"") != std::string::npos);

    smartscale::StatusPayload st;
    st.device_id = "esp32s3-scale-01";
    st.cluster_id = "home-main";
    st.status = "online";
    st.timestamp_iso = "2026-11-29T00:00:00Z";
    std::string status_json = smartscale::serialize_status(smartscale::ProtocolMode::kSmartScaleV1, st);
    EXPECT_TRUE(status_json.find("\"status\":\"online\"") != std::string::npos);
    EXPECT_TRUE(status_json.find("\"deviceType\":\"esp32s3\"") != std::string::npos);
}

void test_ack_and_enroll_parsing() {
    const std::string profiled_json =
        R"({"schemaVersion":"1.0","correlationId":"c-1","deviceId":"esp32s3-scale-01",)"
        R"("profileId":"p-9","profileName":"Gabriel","weightKg":78.65,"cosineDistance":0.142})";
    smartscale::ProfiledAck p_ack;
    EXPECT_TRUE(smartscale::parse_profiled_ack(profiled_json, p_ack));
    EXPECT_TRUE(p_ack.correlation_id == "c-1");
    EXPECT_TRUE(p_ack.profile_id == "p-9");
    EXPECT_TRUE(p_ack.profile_name == "Gabriel");
    EXPECT_TRUE(std::fabs(p_ack.weight_kg - 78.65) < 1e-4);
    EXPECT_TRUE(std::fabs(p_ack.cosine_distance - 0.142) < 1e-4);

    const std::string failed_json =
        R"({"schemaVersion":"1.0","correlationId":"c-2","reason":"NO_PROFILE_MATCH",)"
        R"("message":"Above threshold","bestDistance":0.61,"retryAllowed":true})";
    smartscale::FailedAck f_ack;
    EXPECT_TRUE(smartscale::parse_failed_ack(failed_json, f_ack));
    EXPECT_TRUE(f_ack.correlation_id == "c-2");
    EXPECT_TRUE(f_ack.reason == "NO_PROFILE_MATCH");
    EXPECT_TRUE(f_ack.retry_allowed == true);
    EXPECT_TRUE(f_ack.best_distance.has_value());
    EXPECT_TRUE(std::fabs(*f_ack.best_distance - 0.61) < 1e-4);

    const std::string enroll_json = R"({"profileId":"prof-abc","sampleCount":5})";
    smartscale::EnrollStartCommand cmd;
    EXPECT_TRUE(smartscale::parse_enroll_start(enroll_json, cmd));
    EXPECT_TRUE(cmd.profile_id == "prof-abc");
    EXPECT_TRUE(cmd.sample_count == 5);
}

}  // namespace

int main() {
    test_topic_builders();
    test_json_serialization();
    test_ack_and_enroll_parsing();
    if (g_failures > 0) {
        std::cerr << g_failures << " assertion(s) failed\n";
        return EXIT_FAILURE;
    }
    std::cout << "test_protocol_codec: ALL PASSED\n";
    return EXIT_SUCCESS;
}
