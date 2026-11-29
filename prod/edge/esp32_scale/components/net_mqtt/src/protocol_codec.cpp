#include "protocol_codec.hpp"

#include <cmath>
#include <cstdio>
#include <cstdlib>
#include <utility>

namespace smartscale {

namespace {

void append_escaped_json_string(std::string& out, const std::string& s) {
    out.push_back('"');
    for (unsigned char ch : s) {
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

// Lightweight exception-free recursive-descent JSON parser for MQTT acknowledgement payloads.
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

    static bool parse_hex4(const std::string& s, std::size_t pos, unsigned int& out) noexcept {
        if (pos + 4 > s.size()) {
            return false;
        }
        unsigned int val = 0;
        for (std::size_t i = 0; i < 4; ++i) {
            const char h = s[pos + i];
            val <<= 4;
            if (h >= '0' && h <= '9') {
                val |= static_cast<unsigned int>(h - '0');
            } else if (h >= 'a' && h <= 'f') {
                val |= static_cast<unsigned int>(10 + (h - 'a'));
            } else if (h >= 'A' && h <= 'F') {
                val |= static_cast<unsigned int>(10 + (h - 'A'));
            } else {
                return false;
            }
        }
        out = val;
        return true;
    }

    static void append_utf8(std::string& out, unsigned int cp) {
        if (cp <= 0x7F) {
            out.push_back(static_cast<char>(cp));
        } else if (cp <= 0x7FF) {
            out.push_back(static_cast<char>(0xC0 | ((cp >> 6) & 0x1F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xE0 | ((cp >> 12) & 0x0F)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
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
                        out.push_back('"');
                        break;
                    case '\\':
                        out.push_back('\\');
                        break;
                    case '/':
                        out.push_back('/');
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
                        unsigned int cp = 0;
                        if (!parse_hex4(src_, pos_, cp)) {
                            return false;
                        }
                        pos_ += 4;
                        append_utf8(out, cp);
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
        const std::size_t start = pos_;
        if (src_[pos_] == '-') {
            ++pos_;
            if (pos_ >= src_.size()) {
                return false;
            }
        }
        if (src_[pos_] == '0') {
            ++pos_;
        } else if (src_[pos_] >= '1' && src_[pos_] <= '9') {
            while (pos_ < src_.size() && src_[pos_] >= '0' && src_[pos_] <= '9') {
                ++pos_;
            }
        } else {
            return false;
        }

        if (pos_ < src_.size() && src_[pos_] == '.') {
            ++pos_;
            if (pos_ >= src_.size() || src_[pos_] < '0' || src_[pos_] > '9') {
                return false;
            }
            while (pos_ < src_.size() && src_[pos_] >= '0' && src_[pos_] <= '9') {
                ++pos_;
            }
        }

        if (pos_ < src_.size() && (src_[pos_] == 'e' || src_[pos_] == 'E')) {
            ++pos_;
            if (pos_ < src_.size() && (src_[pos_] == '+' || src_[pos_] == '-')) {
                ++pos_;
            }
            if (pos_ >= src_.size() || src_[pos_] < '0' || src_[pos_] > '9') {
                return false;
            }
            while (pos_ < src_.size() && src_[pos_] >= '0' && src_[pos_] <= '9') {
                ++pos_;
            }
        }

        const std::string token = src_.substr(start, pos_ - start);
        char* end_ptr = nullptr;
        const double val = std::strtod(token.c_str(), &end_ptr);
        if (end_ptr != token.c_str() + token.size() || !std::isfinite(val)) {
            return false;
        }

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
            if (pos_ >= src_.size()) {
                return false;
            }
            if (src_[pos_] == ']') {
                ++pos_;
                return true;
            }
            if (src_[pos_] != ',') {
                return false;
            }
            ++pos_;
            skip_ws();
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
            skip_ws();

            JsonValue val;
            if (!parse_value(val, depth)) {
                return false;
            }
            out.object_val.emplace_back(std::move(key), std::move(val));

            skip_ws();
            if (pos_ >= src_.size()) {
                return false;
            }
            if (src_[pos_] == '}') {
                ++pos_;
                return true;
            }
            if (src_[pos_] != ',') {
                return false;
            }
            ++pos_;
        }
        return false;
    }

    const std::string& src_;
    std::size_t pos_ = 0;
};

}  // namespace

std::string serialize_unprofiled(const UnprofiledPayload& payload) {
    std::string out;
    out.reserve(192 + payload.embedding.size() * 11);

    out.append("{\"correlationId\":");
    append_escaped_json_string(out, payload.correlation_id);
    out.append(",\"weightKg\":");
    append_fixed_2(out, payload.weight_kg);
    out.append(",\"measuredAt\":");
    append_escaped_json_string(out, payload.measured_at_iso);
    out.append(",\"embedding\":");
    append_float_array(out, payload.embedding);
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
    const JsonValue* pid = root.find("profileId");
    const JsonValue* pname = root.find("profileName");
    const JsonValue* mid = root.find("measurementId");
    const JsonValue* weight = root.find("weightKg");
    const JsonValue* dist = root.find("cosineDistance");

    if (corr == nullptr || corr->type != JsonValue::Type::kString || corr->str_val.empty()) {
        return false;
    }
    if (pid == nullptr || pid->type != JsonValue::Type::kString || pid->str_val.empty()) {
        return false;
    }
    if (pname == nullptr || pname->type != JsonValue::Type::kString) {
        return false;
    }
    if (mid == nullptr || mid->type != JsonValue::Type::kString || mid->str_val.empty()) {
        return false;
    }
    if (weight == nullptr || weight->type != JsonValue::Type::kNumber) {
        return false;
    }
    if (dist == nullptr || dist->type != JsonValue::Type::kNumber) {
        return false;
    }

    out.correlation_id = corr->str_val;
    out.profile_id = pid->str_val;
    out.profile_name = pname->str_val;
    out.measurement_id = mid->str_val;
    out.weight_kg = weight->num_val;
    out.cosine_distance = dist->num_val;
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
    const JsonValue* best_dist = root.find("bestDistance");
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

    std::optional<double> parsed_dist;
    if (best_dist != nullptr && best_dist->type != JsonValue::Type::kNull) {
        if (best_dist->type != JsonValue::Type::kNumber) {
            return false;
        }
        parsed_dist = best_dist->num_val;
    }

    out.correlation_id = corr->str_val;
    out.reason = reason->str_val;
    out.best_distance = parsed_dist;
    out.retry_allowed = retry->bool_val;
    return true;
}

}  // namespace smartscale
