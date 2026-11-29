#pragma once
#include <stdint.h>
static constexpr uintptr_t kVtClassicBlurRect=0x1163ef0;
static constexpr uintptr_t kVtBlurRect=0x1163e20;
static constexpr uintptr_t kEngineGetLocalCoverage=0xc30cd4;
static constexpr unsigned char kEngineLocalCoverageBytes[]={237,51,186,109,235,43,1,109,233,35,2,109,253,123,3,169,246,87,4,169,244,79,5,169};

static constexpr unsigned kNativeMaterialRect=832;
static constexpr unsigned kNativeMaterialHasShape=849;

// Native initClassicBlurRectV2 stores its final four double clip parameters
// at control+0xc8/+0xd8; object begins at control+0x18.
static constexpr unsigned kClassicClipRect=176;

static constexpr uintptr_t kRuntimeSnapshotJoin=0xd12d24;
static constexpr unsigned char kRuntimeSnapshotJoinBytes[]={232,163,71,57,168,15,0,54,251,195,1,145,96,123,64,249,96,17,0,180,8,0,64,249};

static constexpr uintptr_t kNativeGlassShared=0x7e6624;
static constexpr uintptr_t kNativeGlassEquals=0x7e68cc;
static constexpr unsigned char kNativeGlassEqualsBytes[]={0,40,64,189,33,40,64,189,232,77,130,82,104,80,167,114,0,212,161,126,1,1,39,30};

static constexpr uintptr_t kEngineInitCompose=0xe8b544;
