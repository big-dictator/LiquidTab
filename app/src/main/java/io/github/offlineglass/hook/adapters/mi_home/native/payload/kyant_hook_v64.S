.text
.global mi_home_save_layer_hook
.hidden mi_home_save_layer_hook
.hidden mi_home_save_layer_original
.type mi_home_save_layer_hook, %function
mi_home_save_layer_hook:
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
    mov x1, x3
    add x2, sp, #224
    ldr x3, [sp, #16]
    bl mi_home_choose_filter
    mov x9, x0
    ldp x0, x1, [sp, #0]
    ldp x2, x3, [sp, #16]
    mov x3, x9
    ldp x4, x5, [sp, #32]
    ldp x6, x7, [sp, #48]
    ldp x8, x30, [sp, #64]
    ldp q0, q1, [sp, #80]
    ldp q2, q3, [sp, #112]
    ldp q4, q5, [sp, #144]
    ldp q6, q7, [sp, #176]
    add sp, sp, #224
    adrp x17, :got:mi_home_save_layer_original
    ldr x17, [x17, :got_lo12:mi_home_save_layer_original]
    ldr x17, [x17]
    br x17
.size mi_home_save_layer_hook, .-mi_home_save_layer_hook
.global mi_home_hyper_material_hook
.hidden mi_home_hyper_material_hook
.hidden mi_home_hyper_material_original
.type mi_home_hyper_material_hook, %function
mi_home_hyper_material_hook:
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
    mov x0, x1
    bl mi_home_skip_native_material
    mov x10, x0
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
    cbnz x10, .Lgallery_own_material
    adrp x17, mi_home_hyper_material_original
    ldr x17, [x17, :lo12:mi_home_hyper_material_original]
    br x17
.Lgallery_own_material:
    mov w0, #0
    ret
.size mi_home_hyper_material_hook, .-mi_home_hyper_material_hook

.section .note.GNU-stack,"",%progbits

.text
.global mi_home_runtime_hook
.hidden mi_home_runtime_hook
.hidden mi_home_runtime_original
.type mi_home_runtime_hook, %function
mi_home_runtime_hook:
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
    mov x1, x1
    bl mi_home_runtime_inputs
    mov x9, x0
    ldp x0, x1, [sp, #0]
    ldp x2, x3, [sp, #16]
    mov x1, x9
    ldp x4, x5, [sp, #32]
    ldp x6, x7, [sp, #48]
    ldp x8, x30, [sp, #64]
    ldp q0, q1, [sp, #80]
    ldp q2, q3, [sp, #112]
    ldp q4, q5, [sp, #144]
    ldp q6, q7, [sp, #176]
    add sp, sp, #224
    adrp x17, :got:mi_home_runtime_original
    ldr x17, [x17, :got_lo12:mi_home_runtime_original]
    ldr x17, [x17]
    br x17
.size mi_home_runtime_hook, .-mi_home_runtime_hook

.text
.global mi_home_clip_hook
.hidden mi_home_clip_hook
.hidden mi_home_clip_original
.type mi_home_clip_hook, %function
mi_home_clip_hook:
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
    bl mi_home_observe_clip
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
    adrp x17, :got:mi_home_clip_original
    ldr x17, [x17, :got_lo12:mi_home_clip_original]
    ldr x17, [x17]
    br x17
.size mi_home_clip_hook, .-mi_home_clip_hook

.text
.global mi_home_runtime_snapshot_hook
.hidden mi_home_runtime_snapshot_hook
.hidden mi_home_runtime_snapshot_original
.type mi_home_runtime_snapshot_hook, %function
mi_home_runtime_snapshot_hook:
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
    mov x0, x22
    add x1, sp, #576
    mov x2, x20
    bl mi_home_runtime_snapshot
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
    adrp x17, :got:mi_home_runtime_snapshot_original
    ldr x17, [x17, :got_lo12:mi_home_runtime_snapshot_original]
    ldr x17, [x17]
    br x17
.size mi_home_runtime_snapshot_hook, .-mi_home_runtime_snapshot_hook

.text
.global mi_home_copy_native_filter
.hidden mi_home_copy_native_filter
.type mi_home_copy_native_filter,%function
mi_home_copy_native_filter:
 mov x8,x0
 mov x0,x1
 br x2
.size mi_home_copy_native_filter,.-mi_home_copy_native_filter

.text
.global mi_home_dart_image_hook
.hidden mi_home_dart_image_hook
.type mi_home_dart_image_hook,%function
mi_home_dart_image_hook:
 sub sp,sp,#48
 stp x9,x10,[sp]
 stp x11,x12,[sp,#16]
 mrs x9,nzcv
 str x9,[sp,#32]
 adrp x9,mi_home_drag_returns
 add x9,x9,:lo12:mi_home_drag_returns
 mov x10,#0
 mov x11,#0
1:
 ldr x12,[x9,x11,lsl #3]
 cmp x30,x12
 csinc x10,x10,xzr,ne
 add x11,x11,#1
 cmp x11,#3
 b.lo 1b
 adrp x9,mi_home_ui_drag_draw
 str x10,[x9,:lo12:mi_home_ui_drag_draw]
 ldr x9,[sp,#32]
 msr nzcv,x9
 ldp x9,x10,[sp]
 ldp x11,x12,[sp,#16]
 add sp,sp,#48
 adrp x17,mi_home_dart_image_original
 ldr x17,[x17,:lo12:mi_home_dart_image_original]
 br x17
.size mi_home_dart_image_hook,.-mi_home_dart_image_hook
