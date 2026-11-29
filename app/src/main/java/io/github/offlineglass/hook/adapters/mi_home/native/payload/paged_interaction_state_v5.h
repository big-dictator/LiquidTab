#pragma once
#include "paged_semantic_contract_v5.h"
namespace home_interactions {
struct State {
    home_semantics::InteractionSnapshot graph;
    uint64_t source_id,source_active;
    double anchor[4],density,native_blur_dp;
};
}
