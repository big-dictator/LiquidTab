#pragma once
#include <stdint.h>
static constexpr uintptr_t kWidgetImage_draw=12883148;
static constexpr uintptr_t kWidgetImage_canvas_field=464;
static constexpr uintptr_t kWidgetImage_canvas_vtable=18362816;
static constexpr uintptr_t kWidgetImage_image_vtable=18440216;
static constexpr uintptr_t kWidgetImage_wrapper_vtable=18440384;
static constexpr uintptr_t kWidgetImage_gpu_vtable=18434416;
static constexpr uintptr_t kWidgetImage_gpu_size=15330372;
static constexpr uintptr_t kWidgetImage_impeller_vtable=18369984;
static constexpr uintptr_t kWidgetImage_impeller_size=12973796;
struct WidgetImageCheck{uintptr_t pc;unsigned size;unsigned char bytes[96];};
static constexpr WidgetImageCheck kWidgetImageChecks[]={
{12883148,96,{239,59,182,109,237,51,1,109,235,43,2,109,233,35,3,109,253,123,4,169,252,111,5,169,250,103,6,169,248,95,7,169,246,87,8,169,244,79,9,169,255,67,13,209,8,0,64,249,250,3,5,42,245,3,4,42,248,3,3,170,246,3,0,170,249,3,2,170,8,209,65,249,247,3,1,170,252,195,4,145,0,1,63,214,1,0,64,249,224,131,9,145,172,89,255,151}},
{12923260,8,{0,64,7,145,192,3,95,214}},
{15476228,16,{8,8,64,249,104,0,0,180,0,13,64,249,192,3,95,214}},
{15476136,24,{10,8,64,249,106,1,0,180,73,25,64,249,64,129,194,60,0,1,128,61,201,0,0,180}},
{12918008,24,{128,66,7,145,17,49,255,151,147,226,3,249,244,79,77,169,246,87,76,169,254,67,64,249}},
{15330372,32,{254,87,190,169,244,79,1,169,20,8,64,249,20,2,0,180,129,34,0,145,32,0,128,82,209,30,224,151,147,18,64,249}},
{12973796,32,{0,8,64,249,224,0,0,180,254,15,31,248,8,0,64,249,8,21,64,249,0,1,63,214,32,124,96,179,254,7,65,248}},
{12973756,32,{9,12,64,249,0,4,192,61,0,1,128,61,201,0,0,180,254,15,31,248,33,33,0,145,32,0,128,82,10,28,233,151}},
};
