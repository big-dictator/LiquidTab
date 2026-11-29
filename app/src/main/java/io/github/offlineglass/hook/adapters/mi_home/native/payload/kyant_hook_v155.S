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
    mov x9,x0
    mov x0,x1
    mov x1,x9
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
    ldr x2, [sp, #40] // original native RenderFilter coverage Rect argument x5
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
    bl mi_home_prepare_clip
    str x0, [sp, #8] // verified native geometry, same call lifetime and ABI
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
.global mi_home_end_replay_hook
.hidden mi_home_end_replay_hook
.type mi_home_end_replay_hook,%function
mi_home_end_replay_hook:
 sub sp,sp,#64
 stp x0,x30,[sp]
 str x8,[sp,#16]
 adrp x17,mi_home_end_replay_original
 ldr x17,[x17,:lo12:mi_home_end_replay_original]
 blr x17
 stp x0,x1,[sp,#32]
 str q0,[sp,#48]
 ldr x0,[sp]
 bl mi_home_end_replay
 ldp x0,x1,[sp,#32]
 ldr q0,[sp,#48]
 ldr x30,[sp,#8]
 add sp,sp,#64
 ret
.size mi_home_end_replay_hook,.-mi_home_end_replay_hook

.text
.global mi_home_quality_add_hook
.hidden mi_home_quality_add_hook
.hidden mi_home_quality_add_original
.type mi_home_quality_add_hook, %function
mi_home_quality_add_hook:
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
    ldr x0,[sp]
    mov x1,#0
    bl mi_home_quality_window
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
    adrp x17, :got:mi_home_quality_add_original
    ldr x17, [x17, :got_lo12:mi_home_quality_add_original]
    ldr x17, [x17]
    br x17
.size mi_home_quality_add_hook, .-mi_home_quality_add_hook

.text
.global mi_home_quality_readd_hook
.hidden mi_home_quality_readd_hook
.hidden mi_home_quality_readd_original
.type mi_home_quality_readd_hook, %function
mi_home_quality_readd_hook:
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
    ldr x0,[sp]
    mov x1,#1
    bl mi_home_quality_window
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
    adrp x17, :got:mi_home_quality_readd_original
    ldr x17, [x17, :got_lo12:mi_home_quality_readd_original]
    ldr x17, [x17]
    br x17
.size mi_home_quality_readd_hook, .-mi_home_quality_readd_hook

.text
.global mi_home_quality_vsync_hook
.hidden mi_home_quality_vsync_hook
.hidden mi_home_quality_vsync_original
.type mi_home_quality_vsync_hook, %function
mi_home_quality_vsync_hook:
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
    ldr x0,[sp]
    mov x1,#0
    bl mi_home_quality_vsync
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
    adrp x17, :got:mi_home_quality_vsync_original
    ldr x17, [x17, :got_lo12:mi_home_quality_vsync_original]
    ldr x17, [x17]
    br x17
.size mi_home_quality_vsync_hook, .-mi_home_quality_vsync_hook

// Verified internal engine ABI: out=x0, sigma=s0/s1, tile/flags=x1..x6,
// vector ranges=x7/sp[0..16], optionals=sp[24..48], numeric effects=d2..d6.
// Ordinary raster callback only; this does not enter Dart.
.text
.global mi_home_make_menu_blur
.hidden mi_home_make_menu_blur
.type mi_home_make_menu_blur,%function
mi_home_make_menu_blur:
 sub sp,sp,#80
 str x30,[sp,#64]
 mov x16,x1
 mov x1,#0
 mov x2,#0
 mov x3,#0
 mov x4,#0
 mov x5,#0
 mov x6,#0
 mov x7,#0
 stp xzr,xzr,[sp,#0]
 str xzr,[sp,#16]
 mov x9,#-1
 str x9,[sp,#24]
 stp xzr,xzr,[sp,#32]
 str xzr,[sp,#48]
 fmov d2,xzr
 fmov d3,xzr
 fmov d4,xzr
 fmov d5,xzr
 fmov d6,xzr
 blr x16
 ldr x30,[sp,#64]
 add sp,sp,#80
 ret
.size mi_home_make_menu_blur,.-mi_home_make_menu_blur

// Native snapshot texture submission: preserve all arguments, including the
// verified48-byte outgoing stack area, and all native return registers.
// No DisplayList replay, widget mutation or extra image capture occurs here.
.text
.global mi_home_widget_capture_hook
.hidden mi_home_widget_capture_hook
.type mi_home_widget_capture_hook,%function
mi_home_widget_capture_hook:
 sub sp,sp,#272
 ldp q16,q17,[sp,#272]
 stp q16,q17,[sp]
 ldr q16,[sp,#304]
 str q16,[sp,#32]
 stp x0,x1,[sp,#48]
 stp x2,x3,[sp,#64]
 stp x4,x5,[sp,#80]
 stp x6,x7,[sp,#96]
 stp x8,x30,[sp,#112]
 stp q0,q1,[sp,#128]
 stp q2,q3,[sp,#160]
 stp q4,q5,[sp,#192]
 stp q6,q7,[sp,#224]
 mov x0,x1
 mov x1,x2
 mov x2,x3
 ldr x3,[sp,#48]
 bl mi_home_widget_capture_enter
 ldp x0,x1,[sp,#48]
 ldp x2,x3,[sp,#64]
 ldp x4,x5,[sp,#80]
 ldp x6,x7,[sp,#96]
 ldp x8,x30,[sp,#112]
 ldp q0,q1,[sp,#128]
 ldp q2,q3,[sp,#160]
 ldp q4,q5,[sp,#192]
 ldp q6,q7,[sp,#224]
 adrp x17,:got:mi_home_widget_capture_target
 ldr x17,[x17,:got_lo12:mi_home_widget_capture_target]
 ldr x17,[x17]
 blr x17
 stp x0,x1,[sp,#48]
 stp x2,x3,[sp,#64]
 stp x4,x5,[sp,#80]
 stp x6,x7,[sp,#96]
 stp x8,x30,[sp,#112]
 stp q0,q1,[sp,#128]
 stp q2,q3,[sp,#160]
 stp q4,q5,[sp,#192]
 stp q6,q7,[sp,#224]
 bl mi_home_widget_capture_leave
 ldp x0,x1,[sp,#48]
 ldp x2,x3,[sp,#64]
 ldp x4,x5,[sp,#80]
 ldp x6,x7,[sp,#96]
 ldp x8,x30,[sp,#112]
 ldp q0,q1,[sp,#128]
 ldp q2,q3,[sp,#160]
 ldp q4,q5,[sp,#192]
 ldp q6,q7,[sp,#224]
 add sp,sp,#272
 adrp x17,:got:mi_home_widget_capture_continue
 ldr x17,[x17,:got_lo12:mi_home_widget_capture_continue]
 ldr x17,[x17]
 mov x30,x17
 br x17
.size mi_home_widget_capture_hook,.-mi_home_widget_capture_hook
