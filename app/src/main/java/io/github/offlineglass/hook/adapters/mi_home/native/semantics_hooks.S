.text
.global mi_home_semantics_hook
.hidden mi_home_semantics_hook
.hidden mi_home_semantics_original
.type mi_home_semantics_hook, %function
mi_home_semantics_hook:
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
    bl mi_home_observe_semantics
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
    adrp x17, :got:mi_home_semantics_original
    ldr x17, [x17, :got_lo12:mi_home_semantics_original]
    ldr x17, [x17]
    br x17
.size mi_home_semantics_hook, .-mi_home_semantics_hook

.section .note.GNU-stack,"",%progbits

.text
.global mi_home_semantics_state_hook
.hidden mi_home_semantics_state_hook
.hidden mi_home_semantics_state_original
.type mi_home_semantics_state_hook, %function
mi_home_semantics_state_hook:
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
    bl mi_home_keep_semantics
    mov x9, x0
    ldp x0, x1, [sp, #0]
    mov w1, w9
    ldp x2, x3, [sp, #16]
    ldp x4, x5, [sp, #32]
    ldp x6, x7, [sp, #48]
    ldp x8, x30, [sp, #64]
    ldp q0, q1, [sp, #80]
    ldp q2, q3, [sp, #112]
    ldp q4, q5, [sp, #144]
    ldp q6, q7, [sp, #176]
    add sp, sp, #224
    adrp x17, :got:mi_home_semantics_state_original
    ldr x17, [x17, :got_lo12:mi_home_semantics_state_original]
    ldr x17, [x17]
    br x17
.size mi_home_semantics_state_hook, .-mi_home_semantics_state_hook

