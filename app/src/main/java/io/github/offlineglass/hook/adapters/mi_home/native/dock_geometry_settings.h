#pragma once
#include <atomic>
#include <cstdint>

namespace home_dock {
inline constexpr unsigned kMinHeightPercent = 75;
inline constexpr unsigned kMaxHeightPercent = 130;
struct GeometrySettings {
    unsigned margin = 100;
    unsigned height = 100;

    constexpr uint64_t packed() const { return (uint64_t(height) << 32) | margin; }
    static constexpr GeometrySettings decode(uint64_t value) {
        return {uint32_t(value), uint32_t(value >> 32)};
    }
    constexpr bool valid() const { return margin <= 100 && height >= kMinHeightPercent && height <= kMaxHeightPercent; }
};

class GeometryInbox {
    std::atomic<uint64_t> requested_{GeometrySettings{}.packed()};

public:
    GeometrySettings latest() const { return GeometrySettings::decode(requested_.load(std::memory_order_acquire)); }

    bool submit(GeometrySettings settings) {
        return requested_.exchange(settings.packed(), std::memory_order_acq_rel) != settings.packed();
    }

    bool update(bool height, unsigned value) {
        auto previous = requested_.load(std::memory_order_relaxed);
        for (;;) {
            auto next = GeometrySettings::decode(previous);
            (height ? next.height : next.margin) = value;
            if (next.packed() == previous) return false;
            if (requested_.compare_exchange_weak(previous, next.packed(), std::memory_order_acq_rel)) return true;
        }
    }
};
}
