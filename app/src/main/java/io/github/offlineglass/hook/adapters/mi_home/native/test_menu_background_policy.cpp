#include "menu_background_policy.h"
#include <cassert>
#include <limits>
int main(){
 using home_menu_background::has_dim_overlay;
 using home_menu_background::radius;
 assert(!has_dim_overlay(0,0));
 assert(!has_dim_overlay(-0.01,0));
 assert(has_dim_overlay(1.01,0));
 assert(has_dim_overlay(0,.25));
 assert(home_menu_background::dim_alpha(1.01)==1);
 assert(!has_dim_overlay(std::numeric_limits<double>::quiet_NaN(),0));
 assert(has_dim_overlay(0.01,0));
 assert(has_dim_overlay(1,0));
 using home_menu_background::eased_dim_alpha;
 assert(eased_dim_alpha(0,.5)==0);
 assert(eased_dim_alpha(.125,.5)==.21875);
 assert(eased_dim_alpha(.25,.5)==.375);
 assert(eased_dim_alpha(.375,.5)==.46875);
 assert(eased_dim_alpha(.5,.5)==.5);
 assert(eased_dim_alpha(.8,.5)==.5);
 assert(eased_dim_alpha(.5,0)==0);
 home_menu_background::DimTransition transition;
 assert(transition.sample(0,.49)==0);
 const double early=transition.sample(.1,.49);
 assert(early>0 && early<.03);
 assert(transition.sample(.1,.49)==early);
 const double middle=transition.sample(.39,.49);
 assert(middle>early && middle<.30);
 assert(transition.sample(.49,.49)==.49);
 assert(transition.sample(.25,.49)==eased_dim_alpha(.25,.49));
 assert(transition.sample(0,.49)==0);
 const double interrupted=transition.sample(.35,.49);
 const double closing=transition.sample(.34,.49);
 assert(closing<interrupted && interrupted-closing<.02);
 const double reopened=transition.sample(.35,.49);
 assert(reopened>=closing && reopened-closing<.02);
 assert(transition.sample(.49,.49)==.49);
 assert(transition.sample(.2,.2)==.2);
 assert(transition.sample(.2,0)==0);
 assert(radius(400,false,0,2.75,1)==400); // Other blur sources stay native.
 assert(radius(400,true,0,2.75,1)==0);
 assert(radius(400,true,60,2.75,1)==165);
 assert(radius(200,true,60,2.75,.5)==83);
 assert(radius(400,true,100,4,1)==400);
 assert(radius(0,true,100,4,0)==0); // Closing reaches exactly zero.
 assert(radius(400,true,60,0,1)==400); // No guessed density fallback.
 assert(radius(400,true,60,3,std::numeric_limits<double>::quiet_NaN())==400);
}
