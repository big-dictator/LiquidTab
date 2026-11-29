#pragma once
#include <stdint.h>
static constexpr unsigned kWidgetShuttle_capture_join=18260052;
static constexpr unsigned kWidgetShuttle_image_field=31;
static constexpr unsigned kWidgetShuttle_bytes_field=39;
static constexpr unsigned kWidgetShuttle_factory_pool=527232;
static constexpr unsigned kWidgetShuttle_factory=18259116;
static constexpr unsigned kWidgetShuttle_builder_pool=527312;
static constexpr unsigned kWidgetShuttle_snapshot_build=21591536;
static constexpr unsigned kWidgetShuttle_snapshot_size=412;
static constexpr unsigned kWidgetShuttle_source_build=20341792;
struct WidgetShuttleCheck{uintptr_t pc;unsigned char bytes[24];};
static constexpr WidgetShuttleCheck kWidgetShuttleChecks[]={
{18257900,{97,3,66,145,33,192,69,249,195,204,41,148,225,3,0,170,160,3,95,248,1,112,1,184}},
{18259116,{253,121,191,169,253,3,15,170,239,33,1,209,160,31,64,249,1,112,65,184,33,128,28,139}},
{18259964,{234,1,0,148,163,3,95,248,96,240,1,184,112,240,95,56,17,240,95,56,48,10,80,138}},
{18260016,{191,1,0,148,163,3,95,248,96,112,2,184,112,240,95,56,17,240,95,56,48,10,80,138}},
{18260052,{226,3,3,170,97,3,66,145,33,228,69,249,168,202,41,148,161,131,94,248,226,3,0,170}},
{18260508,{97,3,66,145,33,232,69,249,55,202,41,148,160,3,31,248,228,98,36,148,161,3,95,248}},
{21591536,{253,121,191,169,253,3,15,170,239,1,1,209,161,3,31,248,34,240,64,184,66,128,28,139}},
};
