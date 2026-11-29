#pragma once
#include <stdint.h>
static constexpr uintptr_t kFolderSource=0x957cf4;
static constexpr uintptr_t kFolderSourceClear=0x957ce4;
static constexpr uintptr_t kProviderModel=0xeff0;
static constexpr uintptr_t kProviderModelBytes=0x130218;
static constexpr uintptr_t kProviderModelMutex=0xefc4;
static constexpr uintptr_t kProviderHook=0x69f8;
struct InteractionCheck{uintptr_t offset;unsigned char bytes[24];unsigned length;};
static constexpr InteractionCheck kInteractionChecks[]={
{0x957c0c,{253,121,191,169,253,3,15,170,239,65,0,209,162,131,31,248,32,48,67,184,0,128,28,139},24},
{0x957cf4,{34,112,64,248,64,120,127,147,95,4,128,235,96,0,0,84,114,168,75,148,2,112,0,248},24},
{0x957ce4,{224,3,22,170,239,3,29,170,253,121,193,168,192,3,95,214},16},
};

static constexpr uintptr_t kSourceAnchorJoin=0x10e8af4;
static constexpr uintptr_t kShortcutBlurJoin=0x1186138;
static constexpr unsigned char kSourceAnchorBytes[]={32,176,4,184,48,240,95,56,17,240,95,56,48,10,80,138,31,130,92,234,64,0,0,84};
static constexpr unsigned char kShortcutBlurBytes[]={2,8,97,30,64,28,162,78,239,3,29,170,253,121,193,168,192,3,95,214,253,121,191,169};
