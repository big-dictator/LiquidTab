#pragma once
static constexpr unsigned kWidgetFilterEffect=0x40;
struct WidgetFilterSpaceCheck{uintptr_t pc;unsigned char bytes[4];};
static constexpr WidgetFilterSpaceCheck kWidgetFilterSpaceChecks[]={
{0xcfdc3c,{131,2,1,145}},
{0xcfdcb4,{32,1,63,214}},
{0xd0cee0,{8,4,64,249}},
{0xd0cee4,{33,0,65,173}},
{0xd0cee8,{34,12,64,173}},
{0xd0ceec,{20,213,66,169}},
{0xd0cef0,{1,1,3,173}},
{0xd0cef4,{2,13,2,173}},
};
