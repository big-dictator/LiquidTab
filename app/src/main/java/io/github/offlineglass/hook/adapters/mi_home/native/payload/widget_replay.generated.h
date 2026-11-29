#pragma once
#include <stdint.h>
static constexpr uintptr_t kWidgetReplayDraw=8185992;
static constexpr uintptr_t kWidgetReplaySave=8174320;
static constexpr uintptr_t kWidgetReplayRestore=8168704;
static constexpr uintptr_t kWidgetReplayTranslate=8174780;
static constexpr uintptr_t kWidgetReplayScale=8175304;
static constexpr uintptr_t kWidgetReplayClip=8179452;
static constexpr uintptr_t kWidgetReplaySaveLayer=8174484;
static constexpr uintptr_t kWidgetReplayDrawList=8215244;
static constexpr uintptr_t kWidgetReplayImageRecord=8210152;
static constexpr uintptr_t kWidgetReplayPaintOffset=200;
static constexpr uintptr_t kWidgetReplayImageRectOp=119;
static constexpr uintptr_t kWidgetReplayImageRectField=56;
static constexpr uintptr_t kWidgetReplayImageVtable=18440216;
static constexpr uintptr_t kWidgetReplayWrapperVtable=18440384;
static constexpr uintptr_t kWidgetReplayListVtable=18228488;
static constexpr uintptr_t kWidgetReplayBackdropOp=82;
static constexpr uintptr_t kWidgetReplayListOp=126;
struct WidgetReplayCheck {uintptr_t pc;unsigned size;unsigned char bytes[72];};
static constexpr WidgetReplayCheck kWidgetReplayChecks[]={
{8185992,24,{255,67,1,209,254,11,0,249,248,95,2,169,246,87,3,169,244,79,4,169,243,3,6,42}},
{15476228,24,{8,8,64,249,104,0,0,180,0,13,64,249,192,3,95,214,224,3,31,170,192,3,95,214}},
{15476136,24,{10,8,64,249,106,1,0,180,73,25,64,249,64,129,194,60,0,1,128,61,201,0,0,180}},
{8174320,24,{254,87,190,169,244,79,1,169,21,32,72,169,243,3,0,170,180,34,84,56,191,2,8,235}},
{8168704,24,{235,43,184,109,233,35,1,109,253,123,2,169,252,111,3,169,250,103,4,169,248,95,5,169}},
{8174780,24,{255,67,6,209,253,163,0,249,254,103,21,169,248,95,22,169,246,87,23,169,244,79,24,169}},
{8175304,24,{255,67,6,209,253,163,0,249,254,103,21,169,248,95,22,169,246,87,23,169,244,79,24,169}},
{8179452,24,{254,95,189,169,246,87,1,169,244,79,2,169,40,0,64,185,9,121,0,18,8,16,176,18}},
{8174484,24,{255,131,1,209,254,103,2,169,248,95,3,169,246,87,4,169,244,79,5,169,40,64,64,57}},
{8215244,24,{255,195,0,209,232,11,0,253,254,15,0,249,244,79,2,169,51,0,64,249,19,3,0,180}},
{8166272,24,{235,43,184,109,233,35,1,109,253,123,2,169,252,111,3,169,250,103,4,169,248,95,5,169}},
{8155384,24,{255,3,1,209,254,27,0,249,40,0,64,185,31,13,2,113,232,65,0,84,233,202,255,240}},
{8158096,24,{255,131,0,209,41,0,64,249,6,156,67,169,10,172,68,169,232,3,1,170,3,16,64,185}},
{8159704,24,{254,15,29,248,246,87,1,169,244,79,2,169,40,0,64,249,245,3,0,170,224,3,1,170}},
{8210152,24,{255,131,6,209,253,123,20,169,252,111,21,169,250,103,22,169,248,95,23,169,246,87,24,169}},
{8168508,72,{24,100,1,169,8,36,0,249,232,63,64,185,22,16,0,249,0,128,130,60,21,28,0,249,9,32,10,41,32,0,128,82,225,3,20,170,208,112,251,151,160,255,255,52,233,163,73,41,224,90,0,185,232,170,11,45,8,1,9,42,41,0,128,82,233,174,12,45,40,1,40,10}},
};
