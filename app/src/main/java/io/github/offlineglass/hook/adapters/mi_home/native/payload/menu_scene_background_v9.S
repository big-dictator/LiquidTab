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
 ldur x9,[x29,#HOME_BACKDROP_CONTEXT_SPILL]
 ldur w9,[x9,#HOME_BACKDROP_CONTROLLER_FIELD]
 add x9,x9,x28,lsl #32
 ldur w9,[x9,#HOME_BACKDROP_MODE_FIELD]
 add x9,x9,x28,lsl #32
 add x17,x27,#HOME_BACKDROP_MODE_POOL_HIGH,lsl #12
 ldr x17,[x17,#HOME_BACKDROP_MODE_POOL_LOW]
 cmp x9,x17
 b.ne 2f
 ldur x9,[x29,#HOME_BACKDROP_DIM_SPILL]
 ldur d2,[x9,#7]
 fcmp d2,#0.0
 b.gt 1f
2:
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

.text
.global menu_backdrop_color_first_hook
.hidden menu_backdrop_color_first_hook
menu_backdrop_color_first_hook:
 sub sp,sp,#784
 stp x0,x1,[sp,#0]
 stp x2,x3,[sp,#16]
 stp x4,x5,[sp,#32]
 stp x6,x7,[sp,#48]
 stp x8,x9,[sp,#64]
 stp x10,x11,[sp,#80]
 stp x12,x13,[sp,#96]
 stp x14,x15,[sp,#112]
 stp x16,x17,[sp,#128]
 stp x18,x19,[sp,#144]
 stp x20,x21,[sp,#160]
 stp x22,x23,[sp,#176]
 stp x24,x25,[sp,#192]
 stp x26,x27,[sp,#208]
 stp x28,x29,[sp,#224]
 str x30,[sp,#240]
 mrs x9,nzcv
 str x9,[sp,#248]
 stp q0,q1,[sp,#256]
 stp q2,q3,[sp,#288]
 stp q4,q5,[sp,#320]
 stp q6,q7,[sp,#352]
 stp q8,q9,[sp,#384]
 stp q10,q11,[sp,#416]
 stp q12,q13,[sp,#448]
 stp q14,q15,[sp,#480]
 stp q16,q17,[sp,#512]
 stp q18,q19,[sp,#544]
 stp q20,q21,[sp,#576]
 stp q22,q23,[sp,#608]
 stp q24,q25,[sp,#640]
 stp q26,q27,[sp,#672]
 stp q28,q29,[sp,#704]
 stp q30,q31,[sp,#736]
 mov x1,x29
 mov x2,x28
 mov x3,x22
 mov x4,x27
 bl mi_home_backdrop_color
 ldp q0,q1,[sp,#256]
 ldp q2,q3,[sp,#288]
 ldp q4,q5,[sp,#320]
 ldp q6,q7,[sp,#352]
 ldp q8,q9,[sp,#384]
 ldp q10,q11,[sp,#416]
 ldp q12,q13,[sp,#448]
 ldp q14,q15,[sp,#480]
 ldp q16,q17,[sp,#512]
 ldp q18,q19,[sp,#544]
 ldp q20,q21,[sp,#576]
 ldp q22,q23,[sp,#608]
 ldp q24,q25,[sp,#640]
 ldp q26,q27,[sp,#672]
 ldp q28,q29,[sp,#704]
 ldp q30,q31,[sp,#736]
 ldr x9,[sp,#248]
 msr nzcv,x9
 ldp x0,x1,[sp,#0]
 ldp x2,x3,[sp,#16]
 ldp x4,x5,[sp,#32]
 ldp x6,x7,[sp,#48]
 ldp x8,x9,[sp,#64]
 ldp x10,x11,[sp,#80]
 ldp x12,x13,[sp,#96]
 ldp x14,x15,[sp,#112]
 ldp x16,x17,[sp,#128]
 ldp x18,x19,[sp,#144]
 ldp x20,x21,[sp,#160]
 ldp x22,x23,[sp,#176]
 ldp x24,x25,[sp,#192]
 ldp x26,x27,[sp,#208]
 ldp x28,x29,[sp,#224]
 ldr x30,[sp,#240]
 add sp,sp,#784
 adrp x17,menu_backdrop_color_first_resume
 ldr x17,[x17,:lo12:menu_backdrop_color_first_resume]
 br x17

.text
.global menu_backdrop_color_second_hook
.hidden menu_backdrop_color_second_hook
menu_backdrop_color_second_hook:
 sub sp,sp,#784
 stp x0,x1,[sp,#0]
 stp x2,x3,[sp,#16]
 stp x4,x5,[sp,#32]
 stp x6,x7,[sp,#48]
 stp x8,x9,[sp,#64]
 stp x10,x11,[sp,#80]
 stp x12,x13,[sp,#96]
 stp x14,x15,[sp,#112]
 stp x16,x17,[sp,#128]
 stp x18,x19,[sp,#144]
 stp x20,x21,[sp,#160]
 stp x22,x23,[sp,#176]
 stp x24,x25,[sp,#192]
 stp x26,x27,[sp,#208]
 stp x28,x29,[sp,#224]
 str x30,[sp,#240]
 mrs x9,nzcv
 str x9,[sp,#248]
 stp q0,q1,[sp,#256]
 stp q2,q3,[sp,#288]
 stp q4,q5,[sp,#320]
 stp q6,q7,[sp,#352]
 stp q8,q9,[sp,#384]
 stp q10,q11,[sp,#416]
 stp q12,q13,[sp,#448]
 stp q14,q15,[sp,#480]
 stp q16,q17,[sp,#512]
 stp q18,q19,[sp,#544]
 stp q20,q21,[sp,#576]
 stp q22,q23,[sp,#608]
 stp q24,q25,[sp,#640]
 stp q26,q27,[sp,#672]
 stp q28,q29,[sp,#704]
 stp q30,q31,[sp,#736]
 mov x1,x29
 mov x2,x28
 mov x3,x22
 mov x4,x27
 bl mi_home_backdrop_color
 ldp q0,q1,[sp,#256]
 ldp q2,q3,[sp,#288]
 ldp q4,q5,[sp,#320]
 ldp q6,q7,[sp,#352]
 ldp q8,q9,[sp,#384]
 ldp q10,q11,[sp,#416]
 ldp q12,q13,[sp,#448]
 ldp q14,q15,[sp,#480]
 ldp q16,q17,[sp,#512]
 ldp q18,q19,[sp,#544]
 ldp q20,q21,[sp,#576]
 ldp q22,q23,[sp,#608]
 ldp q24,q25,[sp,#640]
 ldp q26,q27,[sp,#672]
 ldp q28,q29,[sp,#704]
 ldp q30,q31,[sp,#736]
 ldr x9,[sp,#248]
 msr nzcv,x9
 ldp x0,x1,[sp,#0]
 ldp x2,x3,[sp,#16]
 ldp x4,x5,[sp,#32]
 ldp x6,x7,[sp,#48]
 ldp x8,x9,[sp,#64]
 ldp x10,x11,[sp,#80]
 ldp x12,x13,[sp,#96]
 ldp x14,x15,[sp,#112]
 ldp x16,x17,[sp,#128]
 ldp x18,x19,[sp,#144]
 ldp x20,x21,[sp,#160]
 ldp x22,x23,[sp,#176]
 ldp x24,x25,[sp,#192]
 ldp x26,x27,[sp,#208]
 ldp x28,x29,[sp,#224]
 ldr x30,[sp,#240]
 add sp,sp,#784
 adrp x17,menu_backdrop_color_second_resume
 ldr x17,[x17,:lo12:menu_backdrop_color_second_resume]
 br x17

.text
.global menu_visibility_first_hook
.hidden menu_visibility_first_hook
menu_visibility_first_hook:
 sub sp,sp,#48
 stp x9,x10,[sp]
 str q2,[sp,#16]
 mrs x10,nzcv
 adrp x9,menu_visibility_calls
 ldr x17,[x9,:lo12:menu_visibility_calls]
 add x17,x17,#1
 str x17,[x9,:lo12:menu_visibility_calls]
 adrp x9,menu_visibility_owned
 ldr x17,[x9,:lo12:menu_visibility_owned]
 cbz x17,1f
 ldur d2,[x29,#HOME_BACKDROP_COLOR_DIM_SPILL]
 fcmp d2,#0.0
 b.le 1f
 add x0,x22,#32
 adrp x9,menu_visibility_forced
 ldr x17,[x9,:lo12:menu_visibility_forced]
 add x17,x17,#1
 str x17,[x9,:lo12:menu_visibility_forced]
1:
 msr nzcv,x10
 ldr q2,[sp,#16]
 ldp x9,x10,[sp]
 add sp,sp,#48
 adrp x17,menu_visibility_first_resume
 ldr x17,[x17,:lo12:menu_visibility_first_resume]
 br x17

.text
.global menu_visibility_second_hook
.hidden menu_visibility_second_hook
menu_visibility_second_hook:
 sub sp,sp,#48
 stp x9,x10,[sp]
 str q2,[sp,#16]
 mrs x10,nzcv
 adrp x9,menu_visibility_calls
 ldr x17,[x9,:lo12:menu_visibility_calls]
 add x17,x17,#1
 str x17,[x9,:lo12:menu_visibility_calls]
 adrp x9,menu_visibility_owned
 ldr x17,[x9,:lo12:menu_visibility_owned]
 cbz x17,1f
 ldur d2,[x29,#HOME_BACKDROP_COLOR_DIM_SPILL]
 fcmp d2,#0.0
 b.le 1f
 add x0,x22,#32
 adrp x9,menu_visibility_forced
 ldr x17,[x9,:lo12:menu_visibility_forced]
 add x17,x17,#1
 str x17,[x9,:lo12:menu_visibility_forced]
1:
 msr nzcv,x10
 ldr q2,[sp,#16]
 ldp x9,x10,[sp]
 add sp,sp,#48
 adrp x17,menu_visibility_second_resume
 ldr x17,[x17,:lo12:menu_visibility_second_resume]
 br x17
