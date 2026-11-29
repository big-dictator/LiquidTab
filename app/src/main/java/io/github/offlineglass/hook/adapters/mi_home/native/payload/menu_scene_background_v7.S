#include "scene_menu_spill.generated.inc"
.text
.global menu_scene_params_hook
.hidden menu_scene_params_hook
.type menu_scene_params_hook,%function
menu_scene_params_hook:
 sub sp,sp,#32
 stp x9,x10,[sp]
 adrp x9,menu_scene_default
 str d0,[x9,:lo12:menu_scene_default]
 adrp x9,menu_scene_samples
 ldr x10,[x9,:lo12:menu_scene_samples]
 add x10,x10,#1
 str x10,[x9,:lo12:menu_scene_samples]
 adrp x9,menu_scene_valid
 ldr x10,[x9,:lo12:menu_scene_valid]
 cbz x10,1f
 adrp x9,menu_scene_config
 ldr d0,[x9,:lo12:menu_scene_config]
1:
 ldp x9,x10,[sp]
 add sp,sp,#32
 adrp x17,menu_scene_params_resume
 ldr x17,[x17,:lo12:menu_scene_params_resume]
 br x17
.global menu_scene_observe_hook
.hidden menu_scene_observe_hook
.type menu_scene_observe_hook,%function
menu_scene_observe_hook:
 sub sp,sp,#32
 stp x9,x10,[sp]
 str x11,[sp,#16]
 adrp x9,menu_scene_trace_count
 ldr x10,[x9,:lo12:menu_scene_trace_count]
 and x11,x10,#255
 add x10,x10,#1
 str x10,[x9,:lo12:menu_scene_trace_count]
 adrp x9,menu_scene_trace
 add x9,x9,:lo12:menu_scene_trace
 add x9,x9,x11,lsl #4
 str d0,[x9]
 str x30,[x9,#8]
 adrp x9,menu_scene_actual
 str d0,[x9,:lo12:menu_scene_actual]
 ldr x11,[sp,#16]
 ldp x9,x10,[sp]
 add sp,sp,#32
 adrp x17,menu_scene_observe_resume
 ldr x17,[x17,:lo12:menu_scene_observe_resume]
 br x17
.section .note.GNU-stack,"",%progbits

.text
.global menu_scene_dim_hook
.hidden menu_scene_dim_hook
menu_scene_dim_hook:
 sub sp,sp,#32
 stp x9,x10,[sp]
 adrp x9,menu_dim_valid
 ldr x10,[x9,:lo12:menu_dim_valid]
 cbz x10,1f
 adrp x9,menu_dim_config
 ldr d0,[x9,:lo12:menu_dim_config]
1:
 ldp x9,x10,[sp]
 add sp,sp,#32
 adrp x17,menu_scene_dim_resume
 ldr x17,[x17,:lo12:menu_scene_dim_resume]
 br x17

.text
.global menu_scene_scale_hook
.hidden menu_scene_scale_hook
menu_scene_scale_hook:
 sub sp,sp,#32
 stp x9,x10,[sp]
 adrp x9,menu_scene_valid
 ldr x10,[x9,:lo12:menu_scene_valid]
 cbz x10,1f
 adrp x9,menu_scene_config
 ldr x10,[x9,:lo12:menu_scene_config]
 cbnz x10,1f
 fmov d0,xzr
1:
 ldp x9,x10,[sp]
 add sp,sp,#32
 adrp x17,menu_scene_scale_resume
 ldr x17,[x17,:lo12:menu_scene_scale_resume]
 br x17

.text
.global menu_dim_observe_hook
.hidden menu_dim_observe_hook
menu_dim_observe_hook:
 sub sp,sp,#64
 stp x9,x10,[sp]
 str x11,[sp,#16]
 str q0,[sp,#32]
 adrp x9,menu_dim_trace_count
 ldr x10,[x9,:lo12:menu_dim_trace_count]
 and x11,x10,#255
 add x10,x10,#1
 str x10,[x9,:lo12:menu_dim_trace_count]
 adrp x9,menu_dim_trace
 add x9,x9,:lo12:menu_dim_trace
 add x9,x9,x11,lsl #4
 str d0,[x9]
 str x30,[x9,#8]
 ldr q0,[sp,#32]
 ldr x11,[sp,#16]
 ldp x9,x10,[sp]
 add sp,sp,#64
 adrp x17,menu_dim_observe_resume
 ldr x17,[x17,:lo12:menu_dim_observe_resume]
 br x17

.text
.global menu_alpha_observe_hook
.hidden menu_alpha_observe_hook
menu_alpha_observe_hook:
 sub sp,sp,#64
 stp x9,x10,[sp]
 str x11,[sp,#16]
 str q0,[sp,#32]
 adrp x9,menu_alpha_trace_count
 ldr x10,[x9,:lo12:menu_alpha_trace_count]
 and x11,x10,#255
 add x10,x10,#1
 str x10,[x9,:lo12:menu_alpha_trace_count]
 adrp x9,menu_alpha_trace
 add x9,x9,:lo12:menu_alpha_trace
 add x9,x9,x11,lsl #4
 str d0,[x9]
 str x30,[x9,#8]
 ldr q0,[sp,#32]
 ldr x11,[sp,#16]
 ldp x9,x10,[sp]
 add sp,sp,#64
 adrp x17,menu_alpha_observe_resume
 ldr x17,[x17,:lo12:menu_alpha_observe_resume]
 br x17

.text
.global menu_scale_observe_hook
.hidden menu_scale_observe_hook
menu_scale_observe_hook:
 sub sp,sp,#64
 stp x9,x10,[sp]
 str x11,[sp,#16]
 str q0,[sp,#32]
 tbz x2,#0,1f
 ldur d0,[x2,#7]
 b 2f
1:
 sbfx x10,x2,#1,#31
 scvtf d0,x10
2:
 adrp x9,menu_scale_trace_count
 ldr x10,[x9,:lo12:menu_scale_trace_count]
 and x11,x10,#255
 add x10,x10,#1
 str x10,[x9,:lo12:menu_scale_trace_count]
 adrp x9,menu_scale_trace
 add x9,x9,:lo12:menu_scale_trace
 add x9,x9,x11,lsl #4
 str d0,[x9]
 str x30,[x9,#8]
 ldr q0,[sp,#32]
 ldr x11,[sp,#16]
 ldp x9,x10,[sp]
 add sp,sp,#64
 adrp x17,menu_scale_observe_resume
 ldr x17,[x17,:lo12:menu_scale_observe_resume]
 br x17

.text
.global menu_backdrop_visible_hook
.hidden menu_backdrop_visible_hook
menu_backdrop_visible_hook:
 sub sp,sp,#48
 stp x9,x10,[sp]
 str q2,[sp,#16]
 mrs x10,nzcv
 ldur x9,[x29,#HOME_BACKDROP_DIM_SPILL]
 ldur d2,[x9,#7]
 fcmp d2,#0.0
 b.gt 1f
 msr nzcv,x10
1:
 add x17,x22,#48
 csel x2,x16,x17,gt
 ldr q2,[sp,#16]
 ldp x9,x10,[sp]
 add sp,sp,#48
 adrp x17,menu_backdrop_visible_resume
 ldr x17,[x17,:lo12:menu_backdrop_visible_resume]
 // The original csel was executed above; the relay uses a NOP for this site.
 br x17
