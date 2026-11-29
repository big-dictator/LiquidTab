#pragma once
#include <stdint.h>
static constexpr int kWidgetFlight_state_cid=6797;
static constexpr int kWidgetFlight_widget_cid=8435;
static constexpr int kWidgetFlight_source_child_join=20331944;
static constexpr int kWidgetFlight_proxy_join=20332116;
static constexpr int kWidgetFlight_source_slot=-48;
static constexpr int kWidgetFlight_context_slot=-16;
static constexpr int kWidgetFlight_state_field=15;
static constexpr int kWidgetFlight_proxy_cid=8033;
static constexpr int kWidgetFlight_empty_pool=25168;
struct WidgetFlightCheck{uintptr_t pc;unsigned char bytes[24];};
static constexpr WidgetFlightCheck kWidgetFlightChecks[]={
{18278540,{96,43,113,249,239,3,29,170,253,121,193,168,192,3,95,214,1,48,65,184,33,128,28,139}},
{20319956,{253,121,191,169,253,3,15,170,239,129,0,209,161,131,31,248,162,3,31,248,163,131,30,248}},
{20330712,{134,176,64,184,198,128,28,139,166,3,31,248,197,240,64,184,165,128,28,139,135,176,65,184}},
{20331840,{10,1,0,148,161,131,93,248,162,131,95,248,160,131,29,248,220,0,0,148,225,3,0,170}},
{20331916,{162,131,93,248,34,240,0,184,162,131,92,248,34,48,1,248,162,131,91,248,34,176,1,184}},
{20331944,{34,240,1,184,162,131,94,248,34,48,2,184,162,3,92,248,34,112,2,184,229,3,1,170}},
{20332024,{161,3,29,248,32,240,0,184,64,0,128,210,32,176,0,184,162,3,94,248,67,48,65,184}},
{20332068,{31,0,22,107,160,5,0,84,92,253,29,148,226,3,0,170,160,131,95,248,162,131,29,248}},
{20332116,{163,131,94,248,160,131,31,248,119,49,248,151,160,3,93,248,1,176,64,184,2,240,64,184}},
{20858704,{113,30,132,210,159,0,17,235,192,0,0,84,104,111,65,145,8,45,66,249,99,111,65,145}},
{28582932,{130,3,155,210,2,53,160,242,141,104,2,20,130,67,148,210,2,53,160,242,138,104,2,20}},
};
