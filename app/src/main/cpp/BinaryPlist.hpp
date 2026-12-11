#ifndef AIRCAST_BINARY_PLIST_HPP
#define AIRCAST_BINARY_PLIST_HPP

#include <cstdint>
#include <cstring>
#include <string>
#include <utility>
#include <variant>
#include <vector>

namespace bplist {

struct Value;
using Dict = std::vector<std::pair<std::string, Value>>;
using Array = std::vector<Value>;

struct Data {
    std::vector<uint8_t> bytes;
};

struct Real {
    double value;
};

struct Value {
    std::variant<bool, uint64_t, Real, std::string, Data, Array, Dict> data;

    static Value makeBool(bool v) { return Value{v}; }
    static Value makeInt(uint64_t v) { return Value{v}; }
    static Value makeReal(double v) { return Value{Real{v}}; }
    static Value makeString(std::string v) { return Value{std::move(v)}; }
    static Value makeData(std::vector<uint8_t> v) { return Value{Data{std::move(v)}}; }
    static Value makeArray(Array v) { return Value{std::move(v)}; }
    static Value makeDict(Dict v) { return Value{std::move(v)}; }
};

namespace detail {

inline void appendBe16(std::vector<uint8_t>& out, uint16_t v) {
    out.push_back(static_cast<uint8_t>((v >> 8) & 0xFF));
    out.push_back(static_cast<uint8_t>(v & 0xFF));
}

inline void appendBe32(std::vector<uint8_t>& out, uint32_t v) {
    out.push_back(static_cast<uint8_t>((v >> 24) & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 16) & 0xFF));
    out.push_back(static_cast<uint8_t>((v >> 8) & 0xFF));
    out.push_back(static_cast<uint8_t>(v & 0xFF));
}

inline void appendBe64(std::vector<uint8_t>& out, uint64_t v) {
    for (int shift = 56; shift >= 0; shift -= 8) {
        out.push_back(static_cast<uint8_t>((v >> shift) & 0xFF));
    }
}

inline void appendIntHeader(std::vector<uint8_t>& out, uint8_t markerHigh, uint64_t len) {
    if (len < 15) {
        out.push_back(static_cast<uint8_t>(markerHigh | len));
    } else if (len <= 0xFF) {
        out.push_back(static_cast<uint8_t>(markerHigh | 0x0F));
        out.push_back(0x10);
        out.push_back(static_cast<uint8_t>(len));
    } else if (len <= 0xFFFF) {
        out.push_back(static_cast<uint8_t>(markerHigh | 0x0F));
        out.push_back(0x11);
        appendBe16(out, static_cast<uint16_t>(len));
    } else {
        out.push_back(static_cast<uint8_t>(markerHigh | 0x0F));
        out.push_back(0x12);
        appendBe32(out, static_cast<uint32_t>(len));
    }
}

struct Node {
    enum Kind { BOOL, INT, REAL, STRING, DATA, ARRAY, DICT } kind;
    bool boolVal{false};
    uint64_t intVal{0};
    double realVal{0.0};
    std::string strVal;
    std::vector<uint8_t> dataVal;
    std::vector<uint32_t> childIds;      // for ARRAY: elements; for DICT: keys followed by values
};

inline uint32_t flatten(const Value& v, std::vector<Node>& nodes) {
    uint32_t myId = static_cast<uint32_t>(nodes.size());
    nodes.emplace_back();

    if (std::holds_alternative<bool>(v.data)) {
        nodes[myId].kind = Node::BOOL;
        nodes[myId].boolVal = std::get<bool>(v.data);
    } else if (std::holds_alternative<uint64_t>(v.data)) {
        nodes[myId].kind = Node::INT;
        nodes[myId].intVal = std::get<uint64_t>(v.data);
    } else if (std::holds_alternative<Real>(v.data)) {
        nodes[myId].kind = Node::REAL;
        nodes[myId].realVal = std::get<Real>(v.data).value;
    } else if (std::holds_alternative<std::string>(v.data)) {
        nodes[myId].kind = Node::STRING;
        nodes[myId].strVal = std::get<std::string>(v.data);
    } else if (std::holds_alternative<Data>(v.data)) {
        nodes[myId].kind = Node::DATA;
        nodes[myId].dataVal = std::get<Data>(v.data).bytes;
    } else if (std::holds_alternative<Array>(v.data)) {
        nodes[myId].kind = Node::ARRAY;
        const auto& arr = std::get<Array>(v.data);
        std::vector<uint32_t> elems;
        elems.reserve(arr.size());
        for (const auto& item : arr) {
            elems.push_back(flatten(item, nodes));
        }
        nodes[myId].childIds = std::move(elems);
    } else if (std::holds_alternative<Dict>(v.data)) {
        nodes[myId].kind = Node::DICT;
        const auto& dict = std::get<Dict>(v.data);
        std::vector<uint32_t> keyIds;
        std::vector<uint32_t> valIds;
        keyIds.reserve(dict.size());
        valIds.reserve(dict.size());
        for (const auto& kv : dict) {
            keyIds.push_back(flatten(Value::makeString(kv.first), nodes));
            valIds.push_back(flatten(kv.second, nodes));
        }
        nodes[myId].childIds.reserve(dict.size() * 2);
        nodes[myId].childIds.insert(nodes[myId].childIds.end(), keyIds.begin(), keyIds.end());
        nodes[myId].childIds.insert(nodes[myId].childIds.end(), valIds.begin(), valIds.end());
    }
    return myId;
}

} // namespace detail

inline std::vector<uint8_t> serialize(const Value& root) {
    std::vector<detail::Node> nodes;
    detail::flatten(root, nodes);

    uint8_t refSize = (nodes.size() <= 0xFF) ? 1 : 2;
    std::vector<uint8_t> out;
    const char header[] = "bplist00";
    out.insert(out.end(), header, header + 8);

    std::vector<uint64_t> offsets;
    offsets.reserve(nodes.size());

    auto writeRef = [&](uint32_t id) {
        if (refSize == 1) {
            out.push_back(static_cast<uint8_t>(id));
        } else {
            detail::appendBe16(out, static_cast<uint16_t>(id));
        }
    };

    for (const auto& node : nodes) {
        offsets.push_back(out.size());
        switch (node.kind) {
            case detail::Node::BOOL:
                out.push_back(node.boolVal ? 0x09 : 0x08);
                break;
            case detail::Node::INT:
                if (node.intVal <= 0xFF) {
                    out.push_back(0x10);
                    out.push_back(static_cast<uint8_t>(node.intVal));
                } else if (node.intVal <= 0xFFFF) {
                    out.push_back(0x11);
                    detail::appendBe16(out, static_cast<uint16_t>(node.intVal));
                } else if (node.intVal <= 0xFFFFFFFFULL) {
                    out.push_back(0x12);
                    detail::appendBe32(out, static_cast<uint32_t>(node.intVal));
                } else {
                    out.push_back(0x13);
                    detail::appendBe64(out, node.intVal);
                }
                break;
            case detail::Node::REAL: {
                out.push_back(0x23); // 8-byte IEEE 754 float
                uint64_t bits = 0;
                static_assert(sizeof(double) == sizeof(uint64_t));
                std::memcpy(&bits, &node.realVal, sizeof(bits));
                detail::appendBe64(out, bits);
                break;
            }
            case detail::Node::STRING:
                detail::appendIntHeader(out, 0x50, node.strVal.size());
                out.insert(out.end(), node.strVal.begin(), node.strVal.end());
                break;
            case detail::Node::DATA:
                detail::appendIntHeader(out, 0x40, node.dataVal.size());
                out.insert(out.end(), node.dataVal.begin(), node.dataVal.end());
                break;
            case detail::Node::ARRAY:
                detail::appendIntHeader(out, 0xA0, node.childIds.size());
                for (uint32_t id : node.childIds) writeRef(id);
                break;
            case detail::Node::DICT:
                detail::appendIntHeader(out, 0xD0, node.childIds.size() / 2);
                for (uint32_t id : node.childIds) writeRef(id);
                break;
        }
    }

    uint64_t offsetTableOffset = out.size();
    uint8_t offsetIntSize = (offsetTableOffset <= 0xFF) ? 1 : ((offsetTableOffset <= 0xFFFF) ? 2 : 4);
    for (uint64_t off : offsets) {
        if (offsetIntSize == 1) {
            out.push_back(static_cast<uint8_t>(off));
        } else if (offsetIntSize == 2) {
            detail::appendBe16(out, static_cast<uint16_t>(off));
        } else {
            detail::appendBe32(out, static_cast<uint32_t>(off));
        }
    }

    // 32-byte trailer
    for (int i = 0; i < 6; ++i) out.push_back(0);
    out.push_back(offsetIntSize);
    out.push_back(refSize);
    detail::appendBe64(out, nodes.size());
    detail::appendBe64(out, 0); // topObject = 0
    detail::appendBe64(out, offsetTableOffset);

    return out;
}

namespace reader {

inline uint64_t readBeUint(const uint8_t* p, size_t len) {
    uint64_t v = 0;
    for (size_t i = 0; i < len; ++i) {
        v = (v << 8) | p[i];
    }
    return v;
}

inline bool readIntCount(
    const uint8_t* buf, size_t size, size_t& cursor, uint8_t lowNibble, uint64_t& outLen
) {
    if (lowNibble < 0x0F) {
        outLen = lowNibble;
        return true;
    }
    if (cursor >= size) return false;
    uint8_t marker = buf[cursor++];
    if ((marker & 0xF0) != 0x10) return false;
    size_t byteCount = 1ULL << (marker & 0x0F);
    if (byteCount > 8 || cursor + byteCount > size) return false;
    outLen = readBeUint(buf + cursor, byteCount);
    cursor += byteCount;
    return true;
}

inline bool readObjectOffset(
    const uint8_t* buf, size_t size,
    uint64_t offsetTableOffset, uint8_t offsetIntSize, uint64_t numObjects,
    uint64_t objIdx, uint64_t& outOffset
) {
    if (objIdx >= numObjects) return false;
    size_t pos = static_cast<size_t>(offsetTableOffset + objIdx * offsetIntSize);
    if (pos + offsetIntSize > size - 32) return false;
    outOffset = readBeUint(buf + pos, offsetIntSize);
    return outOffset < offsetTableOffset;
}

inline bool readStringAt(
    const uint8_t* buf, size_t size, uint64_t offsetTableOffset, uint64_t objOffset, std::string& out
) {
    if (objOffset >= offsetTableOffset) return false;
    size_t cursor = static_cast<size_t>(objOffset);
    uint8_t marker = buf[cursor++];
    uint8_t kind = marker & 0xF0;
    uint64_t count = 0;
    if (!readIntCount(buf, size, cursor, marker & 0x0F, count)) return false;
    if (kind == 0x50) {
        if (cursor + count > offsetTableOffset) return false;
        out.assign(reinterpret_cast<const char*>(buf + cursor), static_cast<size_t>(count));
        return true;
    }
    if (kind == 0x60) {
        // UTF-16BE string: convert basic ASCII code points cleanly
        if (cursor + count * 2 > offsetTableOffset) return false;
        out.clear();
        out.reserve(static_cast<size_t>(count));
        for (uint64_t i = 0; i < count; ++i) {
            uint16_t ch = static_cast<uint16_t>((buf[cursor + i * 2] << 8) | buf[cursor + i * 2 + 1]);
            if (ch < 0x80) {
                out.push_back(static_cast<char>(ch));
            }
        }
        return true;
    }
    return false;
}

inline bool readNumberAt(
    const uint8_t* buf, uint64_t offsetTableOffset, uint64_t objOffset, double& out
) {
    if (objOffset >= offsetTableOffset) return false;
    size_t cursor = static_cast<size_t>(objOffset);
    uint8_t marker = buf[cursor++];
    uint8_t kind = marker & 0xF0;
    uint8_t sub = marker & 0x0F;
    if (kind == 0x10) {
        size_t bytes = 1ULL << sub;
        if (bytes > 8 || cursor + bytes > offsetTableOffset) return false;
        out = static_cast<double>(readBeUint(buf + cursor, bytes));
        return true;
    }
    if (kind == 0x20) {
        size_t bytes = 1ULL << sub;
        if (cursor + bytes > offsetTableOffset) return false;
        if (bytes == 4) {
            uint32_t raw = static_cast<uint32_t>(readBeUint(buf + cursor, 4));
            float f = 0.0f;
            std::memcpy(&f, &raw, sizeof(f));
            out = static_cast<double>(f);
            return true;
        }
        if (bytes == 8) {
            uint64_t raw = readBeUint(buf + cursor, 8);
            double d = 0.0;
            std::memcpy(&d, &raw, sizeof(d));
            out = d;
            return true;
        }
    }
    return false;
}

inline bool readDataAt(
    const uint8_t* buf, uint64_t offsetTableOffset, uint64_t objOffset, std::vector<uint8_t>& out
) {
    if (objOffset >= offsetTableOffset) return false;
    size_t cursor = static_cast<size_t>(objOffset);
    uint8_t marker = buf[cursor++];
    if ((marker & 0xF0) != 0x40) return false;
    uint64_t count = 0;
    if (!readIntCount(buf, static_cast<size_t>(offsetTableOffset), cursor, marker & 0x0F, count)) return false;
    if (cursor + count > offsetTableOffset) return false;
    out.assign(buf + cursor, buf + cursor + count);
    return true;
}

inline bool readUintAt(
    const uint8_t* buf, uint64_t offsetTableOffset, uint64_t objOffset, uint64_t& out
) {
    if (objOffset >= offsetTableOffset) return false;
    size_t cursor = static_cast<size_t>(objOffset);
    uint8_t marker = buf[cursor++];
    if ((marker & 0xF0) != 0x10) return false;
    size_t bytes = 1ULL << (marker & 0x0F);
    if (bytes > 8 || cursor + bytes > offsetTableOffset) return false;
    out = readBeUint(buf + cursor, bytes);
    return true;
}

} // namespace reader

inline bool extractPlayFieldsFromBinaryPlist(
    const std::string& body,
    std::string& outLocation,
    double& outStartPosition
) {
    outLocation.clear();
    outStartPosition = 0.0;

    if (body.size() < 40 || body.rfind("bplist00", 0) != 0) return false;
    const auto* buf = reinterpret_cast<const uint8_t*>(body.data());
    size_t size = body.size();

    const uint8_t* trailer = buf + size - 32;
    uint8_t offsetIntSize = trailer[6];
    uint8_t objectRefSize = trailer[7];
    uint64_t numObjects = reader::readBeUint(trailer + 8, 8);
    uint64_t topObject = reader::readBeUint(trailer + 16, 8);
    uint64_t offsetTableOffset = reader::readBeUint(trailer + 24, 8);

    if (offsetIntSize == 0 || offsetIntSize > 8 || objectRefSize == 0 || objectRefSize > 8) return false;
    if (offsetTableOffset < 8 || offsetTableOffset > size - 32) return false;

    uint64_t rootOffset = 0;
    if (!reader::readObjectOffset(buf, size, offsetTableOffset, offsetIntSize, numObjects, topObject, rootOffset)) {
        return false;
    }

    size_t cursor = static_cast<size_t>(rootOffset);
    uint8_t marker = buf[cursor++];
    if ((marker & 0xF0) != 0xD0) return false;

    uint64_t count = 0;
    if (!reader::readIntCount(buf, size, cursor, marker & 0x0F, count)) return false;
    if (cursor + count * 2 * objectRefSize > offsetTableOffset) return false;

    for (uint64_t i = 0; i < count; ++i) {
        uint64_t keyIdx = reader::readBeUint(buf + cursor + i * objectRefSize, objectRefSize);
        uint64_t valIdx = reader::readBeUint(buf + cursor + (count + i) * objectRefSize, objectRefSize);

        uint64_t keyOff = 0;
        uint64_t valOff = 0;
        if (!reader::readObjectOffset(buf, size, offsetTableOffset, offsetIntSize, numObjects, keyIdx, keyOff)) continue;
        if (!reader::readObjectOffset(buf, size, offsetTableOffset, offsetIntSize, numObjects, valIdx, valOff)) continue;

        std::string key;
        if (!reader::readStringAt(buf, size, offsetTableOffset, keyOff, key)) continue;

        if (key == "Content-Location") {
            reader::readStringAt(buf, size, offsetTableOffset, valOff, outLocation);
        } else if (key == "Start-Position") {
            reader::readNumberAt(buf, offsetTableOffset, valOff, outStartPosition);
        }
    }

    return !outLocation.empty();
}

struct SetupRequestInfo {
    bool isTimingSetup{false};
    bool hasMirrorStream{false};
    bool hasAudioStream{false};
    std::vector<uint8_t> ekey;
    std::vector<uint8_t> eiv;
    uint64_t streamConnectionId{0};
    int audioCt{0};
};

inline bool parseSetupBinaryPlist(const std::string& body, SetupRequestInfo& outInfo) {
    outInfo = SetupRequestInfo{};
    if (body.size() < 40 || body.rfind("bplist00", 0) != 0) return false;
    const auto* buf = reinterpret_cast<const uint8_t*>(body.data());
    size_t size = body.size();

    const uint8_t* trailer = buf + size - 32;
    uint8_t offsetIntSize = trailer[6];
    uint8_t objectRefSize = trailer[7];
    uint64_t numObjects = reader::readBeUint(trailer + 8, 8);
    uint64_t topObject = reader::readBeUint(trailer + 16, 8);
    uint64_t offsetTableOffset = reader::readBeUint(trailer + 24, 8);

    if (offsetIntSize == 0 || offsetIntSize > 8 || objectRefSize == 0 || objectRefSize > 8) return false;
    if (offsetTableOffset < 8 || offsetTableOffset > size - 32) return false;

    uint64_t rootOffset = 0;
    if (!reader::readObjectOffset(buf, size, offsetTableOffset, offsetIntSize, numObjects, topObject, rootOffset)) {
        return false;
    }

    size_t cursor = static_cast<size_t>(rootOffset);
    uint8_t marker = buf[cursor++];
    if ((marker & 0xF0) != 0xD0) return false;

    uint64_t count = 0;
    if (!reader::readIntCount(buf, size, cursor, marker & 0x0F, count)) return false;
    if (cursor + count * 2 * objectRefSize > offsetTableOffset) return false;

    for (uint64_t i = 0; i < count; ++i) {
        uint64_t keyIdx = reader::readBeUint(buf + cursor + i * objectRefSize, objectRefSize);
        uint64_t valIdx = reader::readBeUint(buf + cursor + (count + i) * objectRefSize, objectRefSize);

        uint64_t keyOff = 0;
        uint64_t valOff = 0;
        if (!reader::readObjectOffset(buf, size, offsetTableOffset, offsetIntSize, numObjects, keyIdx, keyOff)) continue;
        if (!reader::readObjectOffset(buf, size, offsetTableOffset, offsetIntSize, numObjects, valIdx, valOff)) continue;

        std::string key;
        if (!reader::readStringAt(buf, size, offsetTableOffset, keyOff, key)) continue;

        if (key == "ekey") {
            outInfo.isTimingSetup = true;
            reader::readDataAt(buf, offsetTableOffset, valOff, outInfo.ekey);
        } else if (key == "eiv") {
            outInfo.isTimingSetup = true;
            reader::readDataAt(buf, offsetTableOffset, valOff, outInfo.eiv);
        } else if (key == "streams") {
            size_t arrCursor = static_cast<size_t>(valOff);
            if (arrCursor < offsetTableOffset && (buf[arrCursor] & 0xF0) == 0xA0) {
                uint8_t arrSub = buf[arrCursor++] & 0x0F;
                uint64_t arrCount = 0;
                if (reader::readIntCount(buf, size, arrCursor, arrSub, arrCount) &&
                    arrCursor + arrCount * objectRefSize <= offsetTableOffset) {
                    for (uint64_t s = 0; s < arrCount; ++s) {
                        uint64_t itemIdx = reader::readBeUint(buf + arrCursor + s * objectRefSize, objectRefSize);
                        uint64_t itemOff = 0;
                        if (!reader::readObjectOffset(buf, size, offsetTableOffset, offsetIntSize, numObjects, itemIdx, itemOff)) continue;
                        size_t dCur = static_cast<size_t>(itemOff);
                        if (dCur >= offsetTableOffset || (buf[dCur] & 0xF0) != 0xD0) continue;
                        uint8_t dSub = buf[dCur++] & 0x0F;
                        uint64_t dCount = 0;
                        if (!reader::readIntCount(buf, size, dCur, dSub, dCount) ||
                            dCur + dCount * 2 * objectRefSize > offsetTableOffset) continue;
                        int streamType = -1;
                        uint64_t connId = 0;
                        int ctVal = 0;
                        for (uint64_t k = 0; k < dCount; ++k) {
                            uint64_t skIdx = reader::readBeUint(buf + dCur + k * objectRefSize, objectRefSize);
                            uint64_t svIdx = reader::readBeUint(buf + dCur + (dCount + k) * objectRefSize, objectRefSize);
                            uint64_t skOff = 0, svOff = 0;
                            if (!reader::readObjectOffset(buf, size, offsetTableOffset, offsetIntSize, numObjects, skIdx, skOff)) continue;
                            if (!reader::readObjectOffset(buf, size, offsetTableOffset, offsetIntSize, numObjects, svIdx, svOff)) continue;
                            std::string sk;
                            if (!reader::readStringAt(buf, size, offsetTableOffset, skOff, sk)) continue;
                            if (sk == "type") {
                                double typeVal = 0.0;
                                if (reader::readNumberAt(buf, offsetTableOffset, svOff, typeVal)) {
                                    streamType = static_cast<int>(typeVal);
                                }
                            } else if (sk == "streamConnectionID") {
                                reader::readUintAt(buf, offsetTableOffset, svOff, connId);
                            } else if (sk == "ct") {
                                double ctNum = 0.0;
                                if (reader::readNumberAt(buf, offsetTableOffset, svOff, ctNum)) {
                                    ctVal = static_cast<int>(ctNum);
                                }
                            }
                        }
                        if (streamType == 110) {
                            outInfo.hasMirrorStream = true;
                            if (connId != 0) outInfo.streamConnectionId = connId;
                        } else if (streamType == 96) {
                            outInfo.hasAudioStream = true;
                            if (ctVal != 0) outInfo.audioCt = ctVal;
                        }
                    }
                }
            }
        }
    }
    return true;
}

} // namespace bplist

#endif // AIRCAST_BINARY_PLIST_HPP
