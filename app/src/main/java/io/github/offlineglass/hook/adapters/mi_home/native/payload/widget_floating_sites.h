#ifndef LIQUIDTAB_HOME_WIDGET_FLOATING_SITES_H
#define LIQUIDTAB_HOME_WIDGET_FLOATING_SITES_H
#include <stdint.h>

struct HomeWidgetFloatingSites {
 uintptr_t fill=0,plain=0,widget_return=0;
 uintptr_t caller[2]{};
 unsigned plain_args[2]{};
 unsigned image_class=0,image_peer=0,image_width=0,image_height=0;
};
#endif
