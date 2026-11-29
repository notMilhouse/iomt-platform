#include <cmath>
#include <cstdlib>
#include <iostream>
#include <string>
#include <vector>

#include "protocol_codec.hpp"

namespace {

int g_failures = 0;

#define EXPECT_TRUE(cond)                                                              \
    do {                                                                               \
        if (!(cond)) {                                                                 \
            std::cerr << "[FAIL] " << __FILE__ << ":" << __LINE__ << ": " #cond "\n";  \
            ++g_failures;                                                              \
        }                                                                              \
    } while (0)

void test_topic_constants() {
    EXPECT_TRUE(std::string(smartscale::kTopicMeasurementTakenUnprofiled) == "MeasurementTakenUnprofiled");
    EXPECT_TRUE(std::string(smartscale::kTopicMeasurementRegisteredProfiled) == "MeasurementRegisteredProfiled");
    EXPECT_TRUE(std::string(smartscale::kTopicMeasurementFailedUnprofiled) == "MeasurementFailedUnprofiled");
}

void test_serialize_unprofiled() {
    smartscale::UnprofiledPayload payload;
    payload.correlation_id = "corr-123-abc";
    payload.weight_kg = 78.654;
    payload.measured_at_iso = "2026-11-29T12:15:30Z";
    payload.embedding.assign(smartscale::kExpectedEmbeddingSize, 0.0f);
    payload.embedding[0] = 0.6f;
    payload.embedding[1] = 0.8f;

    const std::string json = smartscale::serialize_unprofiled(payload);
    EXPECT_TRUE(json.find("\"correlationId\":\"corr-123-abc\"") != std::string::npos);
    EXPECT_TRUE(json.find("\"weightKg\":78.65") != std::string::npos);
    EXPECT_TRUE(json.find("\"measuredAt\":\"2026-11-29T12:15:30Z\"") != std::string::npos);
    EXPECT_TRUE(json.find("\"embedding\":[0.600000,0.800000,0.000000") != std::string::npos);

    // Ensure special characters are properly JSON-escaped
    smartscale::UnprofiledPayload escaped;
    escaped.correlation_id = "id\"with\\slash\n";
    escaped.weight_kg = 0.0;
    escaped.measured_at_iso = "2026-11-29T00:00:00Z";
    escaped.embedding = {1.0f};
    const std::string escaped_json = smartscale::serialize_unprofiled(escaped);
    EXPECT_TRUE(escaped_json.find("\"correlationId\":\"id\\\"with\\\\slash\\n\"") != std::string::npos);
    EXPECT_TRUE(escaped_json.find("\"weightKg\":0.00") != std::string::npos);
}

void test_parse_profiled_ack() {
    const std::string valid_json =
        R"({"correlationId":"c-101","profileId":"prof-9","profileName":"Gabriel Silva",)"
        R"("measurementId":"meas-555","weightKg":78.65,"cosineDistance":0.142})";

    smartscale::ProfiledAck ack;
    EXPECT_TRUE(smartscale::parse_profiled_ack(valid_json, ack));
    EXPECT_TRUE(ack.correlation_id == "c-101");
    EXPECT_TRUE(ack.profile_id == "prof-9");
    EXPECT_TRUE(ack.profile_name == "Gabriel Silva");
    EXPECT_TRUE(ack.measurement_id == "meas-555");
    EXPECT_TRUE(std::fabs(ack.weight_kg - 78.65) < 1e-6);
    EXPECT_TRUE(std::fabs(ack.cosine_distance - 0.142) < 1e-6);

    // Reject missing required fields or malformed JSON
    smartscale::ProfiledAck bad;
    EXPECT_TRUE(!smartscale::parse_profiled_ack(
        R"({"correlationId":"c-101","profileId":"prof-9","profileName":"Gabriel","weightKg":78.65,"cosineDistance":0.1})",
        bad));
    EXPECT_TRUE(!smartscale::parse_profiled_ack(R"({"correlationId":""})", bad));
    EXPECT_TRUE(!smartscale::parse_profiled_ack("not-json", bad));
}

void test_parse_failed_ack() {
    const std::string with_distance =
        R"({"correlationId":"c-202","reason":"NO_PROFILE_MATCH","bestDistance":0.612,"retryAllowed":true})";
    smartscale::FailedAck ack1;
    EXPECT_TRUE(smartscale::parse_failed_ack(with_distance, ack1));
    EXPECT_TRUE(ack1.correlation_id == "c-202");
    EXPECT_TRUE(ack1.reason == "NO_PROFILE_MATCH");
    EXPECT_TRUE(ack1.best_distance.has_value());
    EXPECT_TRUE(std::fabs(*ack1.best_distance - 0.612) < 1e-6);
    EXPECT_TRUE(ack1.retry_allowed == true);

    const std::string without_distance =
        R"({"correlationId":"c-203","reason":"NO_PROFILES_ENROLLED","retryAllowed":false})";
    smartscale::FailedAck ack2;
    EXPECT_TRUE(smartscale::parse_failed_ack(without_distance, ack2));
    EXPECT_TRUE(ack2.correlation_id == "c-203");
    EXPECT_TRUE(ack2.reason == "NO_PROFILES_ENROLLED");
    EXPECT_TRUE(!ack2.best_distance.has_value());
    EXPECT_TRUE(ack2.retry_allowed == false);

    const std::string null_distance =
        R"({"correlationId":"c-204","reason":"INVALID_EMBEDDING","bestDistance":null,"retryAllowed":false})";
    smartscale::FailedAck ack3;
    EXPECT_TRUE(smartscale::parse_failed_ack(null_distance, ack3));
    EXPECT_TRUE(!ack3.best_distance.has_value());
    EXPECT_TRUE(ack3.retry_allowed == false);

    // Reject wrong type for bestDistance or missing retryAllowed
    smartscale::FailedAck bad;
    EXPECT_TRUE(!smartscale::parse_failed_ack(
        R"({"correlationId":"c-205","reason":"ERR","bestDistance":"high","retryAllowed":true})", bad));
    EXPECT_TRUE(!smartscale::parse_failed_ack(
        R"({"correlationId":"c-206","reason":"ERR"})", bad));
}

}  // namespace

int main() {
    test_topic_constants();
    test_serialize_unprofiled();
    test_parse_profiled_ack();
    test_parse_failed_ack();

    if (g_failures > 0) {
        std::cerr << g_failures << " assertion(s) failed\n";
        return EXIT_FAILURE;
    }
    std::cout << "test_protocol_codec: ALL PASSED\n";
    return EXIT_SUCCESS;
}
