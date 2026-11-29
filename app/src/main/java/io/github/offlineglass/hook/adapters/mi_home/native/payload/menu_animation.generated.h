#pragma once
// Generated from current semantic ELF + checked inline menu allocation.
static constexpr uintptr_t kMenuClassicCid=0x24c1;
static constexpr uintptr_t kMenuRectCid=0x24e5;
static constexpr uintptr_t kMenuClassicReady=0x17f9070;
static constexpr uintptr_t kMenuAnimationBegin=0x1185df4;
static constexpr uintptr_t kMenuAnimationEnd=0x1185e94;
static constexpr uintptr_t kNativeClassicEquals=0x7e63b4;
static constexpr uintptr_t kNativeMenuBlurMake=0x7e560c;
static const unsigned char kMenuClassicReadyBytes[]={239,3,29,170,253,121,193,168,192,3,95,214,253,121,191,169};
static const unsigned char kMenuAnimationBeginBytes[]={0,28,32,110,32,32,96,30,208,130,0,145,209,194,0,145,0,194,145,154,160,3,31,248};
static const unsigned char kMenuAnimationEndBytes[]={32,28,161,78,225,3,22,170,100,187,66,145,132,64,64,249,26,0,0,148,225,3,0,170};
static const unsigned char kNativeClassicEqualsBytes[]={0,40,64,189,33,40,64,189,232,77,130,82,104,80,167,114,0,212,161,126,1,1,39,30};
static const unsigned char kNativeMenuBlurMakeBytes[]={255,195,2,209,238,11,0,253,237,51,2,109,235,43,3,109,233,35,4,109,253,123,5,169};
struct MenuBlurAbiCheck {uintptr_t pc;unsigned char bytes[24];};
static constexpr MenuBlurAbiCheck kMenuBlurAbiChecks[]={
{0x7e5644,{243,3,0,170,8,121,0,18,41,121,0,18,31,1,10,107,10,16,176,18,232,167,159,26}},
{0x7e567c,{246,3,7,170,138,64,96,30,107,64,96,30,247,3,6,42,248,3,5,42,249,3,4,42}},
{0x7e56c4,{245,91,64,249,0,43,128,82,0,32,34,30,109,76,32,30,32,32,34,30,110,76,33,30}},
{0x7e572c,{253,163,75,169,21,1,29,235,96,1,0,84,245,13,248,183,224,3,21,170,199,125,37,148}},
{0x7e5808,{233,211,64,185,235,219,64,185,149,98,0,145,232,103,64,249,234,131,67,57,139,170,9,109}},
};
