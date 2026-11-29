#pragma once
#include <stdint.h>
static constexpr unsigned kClock_state_cid=7301;
static constexpr unsigned kClock_widget_cid=8771;
static constexpr unsigned kClock_container_cid=8273;
static constexpr unsigned kClock_model_field=11;
static constexpr unsigned kClock_type_field=283;
static constexpr unsigned kClock_clock_type_exact=4;
static constexpr unsigned kClock_clock_type_min=6;
static constexpr unsigned kClock_clock_type_max=8;
struct ClockOwnerCheck {uintptr_t pc;unsigned char bytes[24];};
static constexpr ClockOwnerCheck kClockOwnerChecks[]={
{18366500,{225,3,0,170,162,131,95,248,163,131,94,248,165,131,93,248,166,3,94,248,160,131,31,248}},
{18367328,{160,176,0,184,176,240,95,56,17,240,95,56,48,10,80,138,31,130,92,234,64,0,0,84}},
{20591132,{113,72,132,210,159,0,17,235,192,0,0,84,104,83,67,145,8,85,66,249,99,83,67,145}},
{24815968,{253,121,191,169,253,3,15,170,239,33,1,209,224,3,1,170,161,131,30,248,3,176,64,184}},
{24816024,{95,32,0,241,76,4,0,84,95,24,0,241,108,1,0,84,95,16,0,241,172,0,0,84}},
{24816080,{4,48,65,184,132,128,28,139,225,3,4,170,226,3,3,170,164,131,31,248,157,1,0,148}},
{24816128,{225,3,0,170,160,3,95,248,32,176,0,184,162,3,94,248,34,240,0,184,160,131,93,252}},
{27962448,{130,67,130,210,162,64,160,242,151,198,4,20,130,195,130,210,226,31,160,242,148,198,4,20}},
{28578536,{130,131,138,210,2,57,160,242,216,108,2,20,130,163,132,210,2,57,160,242,213,108,2,20}},
{29008724,{130,67,134,210,130,68,160,242,214,200,0,20,130,67,142,210,194,76,160,242,186,200,0,20}},
};
