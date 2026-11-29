#include "protocol_codec.hpp"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <utility>

namespace smartscale {

namespace {

void append_json_escaped(std::string& out, const std::string& input) {
    out.push_back('"');
    for (unsigned char ch : input) {
        switch (ch) {
            case '"':
                out.append("\\\"");
                break;
            case '\\':
                out.append("\\\\");
                break;
            case '\b':
                out.append("\\b");
                break;
            case '\f':
                out.append("\\f");
                break;
            case '\n':
                out.append("\\n");
                break;
            case '\r':
                out.append("\\r");
                break;
            case '\t':
                out.append("\\t");
                break;
            default:
                if (ch < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned>(ch));
                    out.append(buf);
                } else {
                    out.push_back(static_cast<char>(ch));
                }
                break;
        }
    }
    out.push_back('"');
}

void append_fixed_2(std::string& out, double value) {
    if (!std::isfinite(value)) {
        value = 0.0;
    }
    const double rounded = std::round(value * 100.0) / 100.0;
    const double normalized = (rounded == 0.0) ? 0.0 : rounded;
    char buf[32];
    std::snprintf(buf, sizeof(buf), "%.2f", normalized);
    out.append(buf);
}

void append_float_array(std::string& out, const std::vector<float>& values) {
    out.push_back('[');
    char buf[32];
    for (std::size_t i = 0; i < values.size(); ++i) {
        if (i > 0) {
            out.push_back(',');
        }
        float v = values[i];
        if (!std::isfinite(v)) {
            v = 0.0f;
        }
        std::snprintf(buf, sizeof(buf), "%.6f", static_cast<double>(v));
        out.append(buf);
    }
    out.push_back(']');
}

// Lightweight exception-free recursive-descent JSON parser for MQTT ack payloads.
struct JsonValue {
    enum class Type {
        kNull,
        kBool,
        kNumber,
        kString,
        kArray,
        kObject
    };

    Type type = Type::kNull;
    bool bool_val = false;
    double num_val = 0.0;
    std::string str_val;
    std::vector<JsonValue> array_val;
    std::vector<std::pair<std::string, JsonValue>> object_val;

    const JsonValue* find(const char* key) const noexcept {
        if (type != Type::kObject) {
            return nullptr;
        }
        for (const auto& entry : object_val) {
            if (entry.first == key) {
                return &entry.second;
            }
        }
        return nullptr;
    }
};

class MiniJsonParser {
public:
    static constexpr int kMaxDepth = 16;

    explicit MiniJsonParser(const std::string& src) noexcept : src_(src) {}

    bool parse(JsonValue& out) noexcept {
        skip_ws();
        if (!parse_value(out, 0)) {
            return false;
        }
        skip_ws();
        return pos_ == src_.size();
    }

private:
    void skip_ws() noexcept {
        while (pos_ < src_.size()) {
            const char c = src_[pos_];
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                ++pos_;
            } else {
                break;
            }
        }
    }

    bool parse_value(JsonValue& out, int depth) noexcept {
        if (depth > kMaxDepth || pos_ >= src_.size()) {
            return false;
        }
        skip_ws();
        if (pos_ >= src_.size()) {
            return false;
        }

        const char c = src_[pos_];
        if (c == '{') {
            return parse_object(out, depth + 1);
        }
        if (c == '[') {
            return parse_array(out, depth + 1);
        }
        if (c == '"') {
            out.type = JsonValue::Type::kString;
            return parse_string(out.str_val);
        }
        if (c == 't' && src_.compare(pos_, 4, "true") == 0) {
            pos_ += 4;
            out.type = JsonValue::Type::kBool;
            out.bool_val = true;
            return true;
        }
        if (c == 'f' && src_.compare(pos_, 5, "false") == 0) {
            pos_ += 5;
            out.type = JsonValue::Type::kBool;
            out.bool_val = false;
            return true;
        }
        if (c == 'n' && src_.compare(pos_, 4, "null") == 0) {
            pos_ += 4;
            out.type = JsonValue::Type::kNull;
            return true;
        }
        if (c == '-' || (c >= '0' && c <= '9')) {
            return parse_number(out);
        }
        return false;
    }

    bool parse_string(std::string& out) noexcept {
        if (pos_ >= src_.size() || src_[pos_] != '"') {
            return false;
        }
        ++pos_;
        out.clear();

        while (pos_ < src_.size()) {
            const char c = src_[pos_++];
            if (c == '"') {
                return true;
            }
            if (static_cast<unsigned char>(c) < 0x20) {
                return false;
            }
            if (c == '\\') {
                if (pos_ >= src_.size()) {
                    return false;
                }
                const char esc = src_[pos_++];
                switch (esc) {
                    case '"':
                    case '\\':
                    case '/':
                        out.push_back(esc);
                        break;
                    case 'b':
                        out.push_back('\b');
                        break;
                    case 'f':
                        out.push_back('\f');
                        break;
                    case 'n':
                        out.push_back('\n');
                        break;
                    case 'r':
                        out.push_back('\r');
                        break;
                    case 't':
                        out.push_back('\t');
                        break;
                    case 'u': {
                        if (pos_ + 4 > src_.size()) {
                            return false;
                        }
                        unsigned int codepoint = 0;
                        for (int i = 0; i < 4; ++i) {
                            const char h = src_[pos_++];
                            codepoint <<= 4;
                            if (h >= '0' && h <= '9') {
                                codepoint |= static_cast<unsigned>(h - '0');
                            } else if (h >= 'a' && h <= 'f') {
                                codepoint |= static_cast<unsigned>(10 + (h - 'a'));
                            } else if (h >= 'A' && h <= 'F') {
                                codepoint |= static_cast<unsigned>(10 + (h - 'A'));
                            } else {
                                return false;
                            }
                        }
                        if (codepoint < 0x80) {
                            out.push_back(static_cast<char>(codepoint));
                        } else if (codepoint < 0x800) {
                            out.push_back(static_cast<char>(0xC0 | (codepoint >> 6)));
                            out.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
                        } else {
                            out.push_back(static_cast<char>(0xE0 | (codepoint >> 12)));
                            out.push_back(static_cast<char>(0x80 | ((codepoint >> 6) & 0x3F)));
                            out.push_back(static_cast<char>(0x80 | (codepoint & 0x3F)));
                        }
                        break;
                    }
                    default:
                        return false;
                }
            } else {
                out.push_back(c);
            }
        }
        return false;
    }

    bool parse_number(JsonValue& out) noexcept {
        const char* start = src_.c_str() + pos_;
        char* end = nullptr;
        const double val = std::strtod(start, &end);
        if (end == start || !std::isfinite(val)) {
            return false;
        }
        pos_ = static_cast<std::size_t>(end - src_.c_str());
        out.type = JsonValue::Type::kNumber;
        out.num_val = val;
        return true;
    }

    bool parse_array(JsonValue& out, int depth) noexcept {
        if (pos_ >= src_.size() || src_[pos_] != '[') {
            return false;
        }
        ++pos_;
        out.type = JsonValue::Type::kArray;
        out.array_val.clear();

        skip_ws();
        if (pos_ < src_.size() && src_[pos_] == ']') {
            ++pos_;
            return true;
        }

        while (pos_ < src_.size()) {
            JsonValue elem;
            if (!parse_value(elem, depth)) {
                return false;
            }
            out.array_val.push_back(std::move(elem));
            skip_ws();
            if (pos_ < src_.size() && src_[pos_] == ',') {
                ++pos_;
                continue;
            }
            if (pos_ < src_.size() && src_[pos_] == ']') {
                ++pos_;
                return true;
            }
            return false;
        }
        return false;
    }

    bool parse_object(JsonValue& out, int depth) noexcept {
        if (pos_ >= src_.size() || src_[pos_] != '{') {
            return false;
        }
        ++pos_;
        out.type = JsonValue::Type::kObject;
        out.object_val.clear();

        skip_ws();
        if (pos_ < src_.size() && src_[pos_] == '}') {
            ++pos_;
            return true;
        }

        while (pos_ < src_.size()) {
            skip_ws();
            std::string key;
            if (!parse_string(key)) {
                return false;
            }
            skip_ws();
            if (pos_ >= src_.size() || src_[pos_] != ':') {
                return false;
            }
            ++pos_;

            JsonValue val;
            if (!parse_value(val, depth)) {
                return false;
            }
            out.object_val.emplace_back(std::move(key), std::move(val));

            skip_ws();
            if (pos_ < src_.size() && src_[pos_] == ',') {
                ++pos_;
                continue;
            }
            if (pos_ < src_.size() && src_[pos_] == '}') {
                ++pos_;
                return true;
            }
            return false;
        }
        return false;
    }

    const std::string& src_;
    std::size_t pos_ = 0;
};

std::string effective_cluster(const std::string& cluster_id) {
    return cluster_id.empty() ? std::string("default") : cluster_id;
}

}  // namespace

std::string topic_unprofiled(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id) {
    if (mode == ProtocolMode::kIomtV1) {
        return "iomt/v1/clusters/" + effective_cluster(cluster_id) + "/modules/" + device_id + "/telemetry/unprofiled";
    }
    return "smartscale/v1/devices/" + device_id + "/measurements/unprofiled";
}

std::string topic_profiled(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id) {
    if (mode == ProtocolMode::kIomtV1) {
        return "iomt/v1/clusters/" + effective_cluster(cluster_id) + "/modules/" + device_id + "/telemetry/profiled";
    }
    return "smartscale/v1/devices/" + device_id + "/measurements/profiled";
}

std::string topic_failed(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id) {
    if (mode == ProtocolMode::kIomtV1) {
        return "iomt/v1/clusters/" + effective_cluster(cluster_id) + "/modules/" + device_id + "/telemetry/failed";
    }
    return "smartscale/v1/devices/" + device_id + "/measurements/failed";
}

std::string topic_status(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id) {
    if (mode == ProtocolMode::kIomtV1) {
        return "iomt/v1/clusters/" + effective_cluster(cluster_id) + "/modules/" + device_id + "/status";
    }
    return "smartscale/v1/devices/" + device_id + "/status";
}

std::string topic_enroll_start(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id) {
    if (mode == ProtocolMode::kIomtV1) {
        return "iomt/v1/clusters/" + effective_cluster(cluster_id) + "/modules/" + device_id + "/enroll/start";
    }
    return "smartscale/v1/devices/" + device_id + "/enroll/start";
}

std::string topic_enroll_sample(ProtocolMode mode, const std::string& device_id, const std::string& cluster_id) {
    if (mode == ProtocolMode::kIomtV1) {
        return "iomt/v1/clusters/" + effective_cluster(cluster_id) + "/modules/" + device_id + "/enroll/sample";
    }
    return "smartscale/v1/devices/" + device_id + "/enroll/sample";
}

std::string serialize_unprofiled(ProtocolMode mode, const UnprofiledPayload& payload) {
    std::string out;
    out.reserve(512 + payload.embedding.size() * 11);

    if (mode == ProtocolMode::kSmartScaleV1) {
        out.append("{\"schemaVersion\":\"1.0\",\"correlationId\":");
        append_json_escaped(out, payload.correlation_id);
        out.append(",\"deviceId\":");
        append_json_escaped(out, payload.device_id);
        out.append(",\"attempt\":");
        out.append(std::to_string(payload.attempt));
        out.append(",\"weightKg\":");
        append_fixed_2(out, payload.weight_kg);
        out.append(",\"measuredAt\":");
        append_json_escaped(out, payload.measured_at_iso);
        out.append(",\"modelVersion\":");
        append_json_escaped(out, payload.model_version);
        out.append(",\"embedding\":");
        append_float_array(out, payload.embedding);
        out.push_back('}');
        return out;
    }

    // iomt/v1 telemetry/unprofiled envelope
    out.append("{\"schemaVersion\":\"2.0\",\"correlationId\":");
    append_json_escaped(out, payload.correlation_id);
    out.append(",\"clusterId\":");
    append_json_escaped(out, effective_cluster(payload.cluster_id));
    out.append(",\"moduleId\":");
    append_json_escaped(out, payload.device_id);
    out.append(",\"attempt\":");
    out.append(std::to_string(payload.attempt));
    out.append(",\"measuredAt\":");
    append_json_escaped(out, payload.measured_at_iso);
    out.append(",\"identity\":{\"modality\":\"face_embedding\",\"modelVersion\":");
    append_json_escaped(out, payload.model_version);
    out.append(",\"vector\":");
    append_float_array(out, payload.embedding);
    out.append("},\"metrics\":[{\"type\":\"WEIGHT_KG\",\"value\":");
    append_fixed_2(out, payload.weight_kg);
    out.append(",\"unit\":\"kg\"}]}");
    return out;
}

std::string serialize_status(ProtocolMode mode, const StatusPayload& payload) {
    std::string out;
    out.reserve(256);

    out.append("{\"deviceId\":");
    append_json_escaped(out, payload.device_id);
    if (mode == ProtocolMode::kIomtV1) {
        out.append(",\"clusterId\":");
        append_json_escaped(out, effective_cluster(payload.cluster_id));
    }
    out.append(",\"deviceType\":");
    append_json_escaped(out, payload.device_type);
    out.append(",\"status\":");
    append_json_escaped(out, payload.status);
    if (!payload.firmware_version.empty()) {
        out.append(",\"firmwareVersion\":");
        append_json_escaped(out, payload.firmware_version);
    }
    if (!payload.timestamp_iso.empty()) {
        out.append(",\"timestamp\":");
        append_json_escaped(out, payload.timestamp_iso);
    }
    out.push_back('}');
    return out;
}

std::string serialize_enroll_sample(ProtocolMode mode, const EnrollSamplePayload& payload) {
    std::string out;
    out.reserve(512 + payload.embedding.size() * 11);

    out.append("{\"schemaVersion\":");
    append_json_escaped(out, mode == ProtocolMode::kIomtV1 ? "2.0" : "1.0");
    out.append(",\"profileId\":");
    append_json_escaped(out, payload.profile_id);
    out.append(",\"deviceId\":");
    append_json_escaped(out, payload.device_id);
    if (mode == ProtocolMode::kIomtV1) {
        out.append(",\"clusterId\":");
        append_json_escaped(out, effective_cluster(payload.cluster_id));
    }
    out.append(",\"sampleIndex\":");
    out.append(std::to_string(payload.sample_index));
    out.append(",\"totalSamples\":");
    out.append(std::to_string(payload.total_samples));
    out.append(",\"modelVersion\":");
    append_json_escaped(out, payload.model_version);
    out.append(",\"embedding\":");
    append_float_array(out, payload.embedding);
    if (!payload.timestamp_iso.empty()) {
        out.append(",\"timestamp\":");
        append_json_escaped(out, payload.timestamp_iso);
    }
    out.push_back('}');
    return out;
}

bool parse_profiled_ack(const std::string& json, ProfiledAck& out) noexcept {
    JsonValue root;
    MiniJsonParser parser(json);
    if (!parser.parse(root) || root.type != JsonValue::Type::kObject) {
        return false;
    }

    const JsonValue* corr = root.find("correlationId");
    const JsonValue* name = root.find("profileName");
    if (corr == nullptr || corr->type != JsonValue::Type::kString || corr->str_val.empty()) {
        return false;
    }
    if (name == nullptr || name->type != JsonValue::Type::kString) {
        return false;
    }

    ProfiledAck parsed;
    parsed.correlation_id = corr->str_val;
    parsed.profile_name = name->str_val;

    if (const JsonValue* pid = root.find("profileId"); pid != nullptr && pid->type == JsonValue::Type::kString) {
        parsed.profile_id = pid->str_val;
    }

    if (const JsonValue* weight = root.find("weightKg"); weight != nullptr && weight->type == JsonValue::Type::kNumber) {
        parsed.weight_kg = weight->num_val;
    } else if (const JsonValue* metrics = root.find("metrics");
               metrics != nullptr && metrics->type == JsonValue::Type::kArray) {
        for (const auto& metric : metrics->array_val) {
            const JsonValue* mtype = metric.find("type");
            const JsonValue* mval = metric.find("value");
            if (mtype != nullptr && mtype->type == JsonValue::Type::kString &&
                mtype->str_val == "WEIGHT_KG" &&
                mval != nullptr && mval->type == JsonValue::Type::kNumber) {
                parsed.weight_kg = mval->num_val;
                break;
            }
        }
    }

    if (const JsonValue* dist = root.find("cosineDistance");
        dist != nullptr && dist->type == JsonValue::Type::kNumber) {
        parsed.cosine_distance = dist->num_val;
    } else if (const JsonValue* conf = root.find("confidence");
               conf != nullptr && conf->type == JsonValue::Type::kNumber) {
        parsed.cosine_distance = conf->num_val;
    }

    out = std::move(parsed);
    return true;
}

bool parse_failed_ack(const std::string& json, FailedAck& out) noexcept {
    JsonValue root;
    MiniJsonParser parser(json);
    if (!parser.parse(root) || root.type != JsonValue::Type::kObject) {
        return false;
    }

    const JsonValue* corr = root.find("correlationId");
    const JsonValue* reason = root.find("reason");
    const JsonValue* retry = root.find("retryAllowed");
    if (corr == nullptr || corr->type != JsonValue::Type::kString || corr->str_val.empty()) {
        return false;
    }
    if (reason == nullptr || reason->type != JsonValue::Type::kString || reason->str_val.empty()) {
        return false;
    }
    if (retry == nullptr || retry->type != JsonValue::Type::kBool) {
        return false;
    }

    FailedAck parsed;
    parsed.correlation_id = corr->str_val;
    parsed.reason = reason->str_val;
    parsed.retry_allowed = retry->bool_val;

    if (const JsonValue* msg = root.find("message"); msg != nullptr && msg->type == JsonValue::Type::kString) {
        parsed.message = msg->str_val;
    }
    if (const JsonValue* best = root.find("bestDistance");
        best != nullptr && best->type == JsonValue::Type::kNumber) {
        parsed.best_distance = best->num_val;
    }

    out = std::move(parsed);
    return true;
}

bool parse_enroll_start(const std::string& json, EnrollStartCommand& out) noexcept {
    JsonValue root;
    MiniJsonParser parser(json);
    if (!parser.parse(root) || root.type != JsonValue::Type::kObject) {
        return false;
    }

    const JsonValue* pid = root.find("profileId");
    if (pid == nullptr || pid->type != JsonValue::Type::kString || pid->str_val.empty()) {
        return false;
    }

    EnrollStartCommand cmd;
    cmd.profile_id = pid->str_val;
    if (const JsonValue* count = root.find("sampleCount");
        count != nullptr && count->type == JsonValue::Type::kNumber) {
        const int n = static_cast<int>(count->num_val);
        if (n >= 1 && n <= 10) {
            cmd.sample_count = n;
        }
    }

    out = std::move(cmd);
    return true;
}

}  // namespace smartscale
