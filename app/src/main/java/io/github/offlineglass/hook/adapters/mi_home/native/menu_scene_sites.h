#pragma once
#include <stdint.h>

struct HomeMenuSceneSites {
 enum Site { Capability,AnimateFirst,AnimateSecond,WrapFirst,WrapSecond,ColorFirst,ColorSecond,
             DimObserve,AlphaObserve,ScaleObserve,Dim,Radius,RadiusObserve,Count };
 uintptr_t sites[Count]{};
 uint64_t color_tag=0,colored_tag=0,ignore_tag=0,expand_tag=0,color_space_pool=0,expand_pool=0;
 unsigned visibility_cid=0,mode_field=0,mode_pool=0;
};
