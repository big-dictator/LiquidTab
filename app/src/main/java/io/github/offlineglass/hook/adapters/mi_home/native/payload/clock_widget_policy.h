#pragma once
namespace home_clock_widget {
inline bool discriminator(long type,unsigned exact,unsigned minimum,unsigned maximum){return type==exact||(type>=minimum&&type<=maximum);}
}
