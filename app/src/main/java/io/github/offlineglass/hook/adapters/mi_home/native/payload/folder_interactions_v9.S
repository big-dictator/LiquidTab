.text
.global mi_home_interaction_semantics_hook
.hidden mi_home_interaction_semantics_hook
.hidden mi_home_interaction_previous
.type mi_home_interaction_semantics_hook, %function
mi_home_interaction_semantics_hook:
    sub sp, sp, #224
    stp x0, x1, [sp, #0]
    stp x2, x3, [sp, #16]
    stp x4, x5, [sp, #32]
    stp x6, x7, [sp, #48]
    stp x8, x30, [sp, #64]
    stp q0, q1, [sp, #80]
    stp q2, q3, [sp, #112]
    stp q4, q5, [sp, #144]
    stp q6, q7, [sp, #176]
    bl mi_home_interaction_observe
    mov x9, x0
    ldp x0, x1, [sp, #0]
    ldp x2, x3, [sp, #16]
    ldp x4, x5, [sp, #32]
    ldp x6, x7, [sp, #48]
    ldp x8, x30, [sp, #64]
    ldp q0, q1, [sp, #80]
    ldp q2, q3, [sp, #112]
    ldp q4, q5, [sp, #144]
    ldp q6, q7, [sp, #176]
    add sp, sp, #224
    adrp x17, :got:mi_home_interaction_previous
    ldr x17, [x17, :got_lo12:mi_home_interaction_previous]
    ldr x17, [x17]
    br x17
.size mi_home_interaction_semantics_hook, .-mi_home_interaction_semantics_hook

.section .note.GNU-stack,"",%progbits

.text
.global mi_home_folder_source_hook
.hidden mi_home_folder_source_hook
.type mi_home_folder_source_hook,%function
mi_home_folder_source_hook:
 sub sp,sp,#32
 stp x9,x10,[sp]
 mrs x9,nzcv
 str x9,[sp,#16]
 ldur x10,[x1,#7]
 adrp x9,mi_home_folder_source_id
 str x10,[x9,:lo12:mi_home_folder_source_id]
 ldur x10,[x29,#-8]
 tst x10,#16
 cset x10,eq
 adrp x9,mi_home_folder_source_active
 str x10,[x9,:lo12:mi_home_folder_source_active]
 ldr x9,[sp,#16]
 msr nzcv,x9
 ldp x9,x10,[sp]
 add sp,sp,#32
 adrp x17,mi_home_folder_source_resume
 ldr x17,[x17,:lo12:mi_home_folder_source_resume]
 br x17
.size mi_home_folder_source_hook,.-mi_home_folder_source_hook
.global mi_home_folder_source_clear_hook
.hidden mi_home_folder_source_clear_hook
.type mi_home_folder_source_clear_hook,%function
mi_home_folder_source_clear_hook:
 str x9,[sp,#-16]!
 adrp x9,mi_home_folder_source_id
 str xzr,[x9,:lo12:mi_home_folder_source_id]
 adrp x9,mi_home_folder_source_active
 str xzr,[x9,:lo12:mi_home_folder_source_active]
 ldr x9,[sp],#16
 adrp x17,mi_home_folder_source_clear_resume
 ldr x17,[x17,:lo12:mi_home_folder_source_clear_resume]
 br x17
.size mi_home_folder_source_clear_hook,.-mi_home_folder_source_clear_hook

.text
.global mi_home_source_anchor_hook
.hidden mi_home_source_anchor_hook
.type mi_home_source_anchor_hook,%function
mi_home_source_anchor_hook:
 sub sp,sp,#32
 stp x9,x10,[sp]
 stp x11,x12,[sp,#16]
 ldur x10,[x0,#7]
 ldur x11,[x0,#15]
 ldur x12,[x0,#23]
 adrp x9,mi_home_source_anchor
 add x9,x9,:lo12:mi_home_source_anchor
 stp x10,x11,[x9]
 ldur x10,[x0,#31]
 stp x12,x10,[x9,#16]
 ldp x9,x10,[sp]
 ldp x11,x12,[sp,#16]
 add sp,sp,#32
 adrp x17,mi_home_source_anchor_resume
 ldr x17,[x17,:lo12:mi_home_source_anchor_resume]
 br x17
.size mi_home_source_anchor_hook,.-mi_home_source_anchor_hook
.global mi_home_shortcut_blur_hook
.hidden mi_home_shortcut_blur_hook
.type mi_home_shortcut_blur_hook,%function
mi_home_shortcut_blur_hook:
 sub sp,sp,#32
 stp x9,x10,[sp]
 mrs x9,nzcv
 str x9,[sp,#16]
 adrp x9,mi_home_source_density
 str d0,[x9,:lo12:mi_home_source_density]
 adrp x9,mi_home_native_blur_dp
 str d1,[x9,:lo12:mi_home_native_blur_dp]
 adrp x9,mi_home_config_blur_valid
 ldr x10,[x9,:lo12:mi_home_config_blur_valid]
 cbz x10,1f
 adrp x9,mi_home_config_blur_bits
 ldr d1,[x9,:lo12:mi_home_config_blur_bits]
1:
 ldr x9,[sp,#16]
 msr nzcv,x9
 ldp x9,x10,[sp]
 add sp,sp,#32
 adrp x17,mi_home_shortcut_blur_resume
 ldr x17,[x17,:lo12:mi_home_shortcut_blur_resume]
 br x17
.size mi_home_shortcut_blur_hook,.-mi_home_shortcut_blur_hook
