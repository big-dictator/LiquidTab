#pragma once
#include <cmath>
#include <stdint.h>
namespace home_menu_background {
inline double dim_alpha(double animated_alpha) {
    if (!std::isfinite(animated_alpha)) return 0;
    return std::fmin(1., std::fmax(0., animated_alpha));
}

inline double eased_dim_alpha(double animated_alpha, double target_alpha) {
    const double alpha = dim_alpha(animated_alpha);
    const double target = dim_alpha(target_alpha);
    if (target == 0) return 0;
    const double progress = dim_alpha(alpha / target);
    // Closing already uses this response.
    return target * progress * (2. - progress);
}

inline double opening_dim_progress(double progress) {
    // The native spring is already front-loaded. Expand its short tail before
    // easing both ends, so a near-terminal native value still draws a distinct
    // wallpaper brightness and the exact native endpoint remains exact.
    const double remaining = std::sqrt(1. - dim_alpha(progress));
    const double elapsed = 1. - remaining;
    return elapsed * elapsed * (1. + 2. * remaining);
}

class DimTransition {
public:
    double sample(double animated_alpha, double target_alpha) {
        const double target = dim_alpha(target_alpha);
        const double progress = target > 0 ? dim_alpha(animated_alpha / target) : 0;
        if (progress == 0) {
            *this = {};
            return 0;
        }
        if (target != target_ && progress_ > 0) {
            // A settings change while the menu is held is a new strength,
            // not a fresh opening animation.
            start_progress_ = progress;
            start_output_ = progress;
            progress_ = progress;
            output_ = progress;
            target_ = target;
            return target * output_;
        }
        target_ = target;
        if (progress == progress_) return target * output_;

        const bool opening = progress > progress_;
        if (opening != opening_) {
            start_progress_ = progress_;
            start_output_ = output_;
            opening_ = opening;
        }
        progress_ = progress;
        if (opening_) {
            const double travel = (progress - start_progress_) / (1. - start_progress_);
            output_ = start_output_ + (1. - start_output_) * opening_dim_progress(travel);
        } else {
            // Preserve the accepted close curve after a full opening and
            // start from the displayed alpha if opening was interrupted.
            output_ = start_output_ * eased_dim_alpha(progress, 1.)
                / eased_dim_alpha(start_progress_, 1.);
        }
        return target * dim_alpha(output_);
    }

private:
    double target_ = 0;
    double progress_ = 0;
    double output_ = 0;
    double start_progress_ = 0;
    double start_output_ = 0;
    bool opening_ = true;
};

inline bool has_dim_overlay(double animated_alpha, double target_alpha) {
    return dim_alpha(animated_alpha) > 0 || dim_alpha(target_alpha) > 0;
}

inline uint64_t radius(uint64_t original, bool scoped, double dp, double density, double ratio) {
    if (!scoped || !std::isfinite(dp) || dp<0 || dp>100 || !std::isfinite(density) ||
        density<=0 || density>8 || !std::isfinite(ratio) || ratio<0 || ratio>1) return original;
    return static_cast<uint64_t>(std::round(dp*density*ratio));
}
}
