#pragma once
#include <stdint.h>
static constexpr uintptr_t kShellFrame=0xe43d60;
static constexpr unsigned char kShellFrameBytes[]={254,87,190,169,244,79,1,169,245,3,0,170,0,0,29,145,243,3,2,170,244,3,1,170};
static constexpr uintptr_t kShellFrameThunk=0xe46924;
static constexpr unsigned char kShellFrameThunkBytes[]={254,87,190,169,244,79,1,169,245,3,0,170,0,224,28,145,243,3,2,170,244,3,1,170};
static constexpr uintptr_t kShellSemantics=0xe42b5c;
static constexpr unsigned char kShellSemanticsBytes[]={255,195,2,209,254,67,0,249,246,87,9,169,244,79,10,169,85,208,59,213,244,3,0,170};
