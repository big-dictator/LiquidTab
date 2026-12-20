.text
.global mi_home_save_layer_hook
.hidden mi_home_save_layer_hook
.hidden mi_home_save_layer_original
.type mi_home_save_layer_hook, %function
mi_home_save_layer_hook:
    // A foreground-only layer has no backdrop for the module to replace.
    cbz x3, .Lhome_save_layer_native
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
    ldr x4, [sp, #8]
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
.Lhome_save_layer_native:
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
    add x1, sp, #224  // caller SP; the verified return slot depends on RenderFilter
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

.global mi_home_widget_share_hook
.hidden mi_home_widget_share_hook
.hidden mi_home_widget_share_original
.hidden mi_home_pass_widget_share
.type mi_home_widget_share_hook,%function
mi_home_widget_share_hook:
 .cfi_startproc
 stp x29,x30,[sp,#-48]!
 .cfi_def_cfa_offset 48
 .cfi_offset x29,-48
 .cfi_offset x30,-40
 stp x0,x8,[sp,#16]
 adrp x16,mi_home_widget_share_original
 ldr x16,[x16,:lo12:mi_home_widget_share_original]
 blr x16
 str x0,[sp,#32]
 ldp x0,x1,[sp,#16]
 bl mi_home_pass_widget_share
 ldr x0,[sp,#32]
 ldp x29,x30,[sp],#48
 .cfi_def_cfa_offset 0
 .cfi_restore x29
 .cfi_restore x30
 ret
 .cfi_endproc
.size mi_home_widget_share_hook,.-mi_home_widget_share_hook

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
 sub sp,sp,#512
 // Caller verification proves at least 64 bytes below the result pair.
 // Forward this whole area so the pooled overload receives SP+48 and SP+56.
 ldp q16,q17,[sp,#512]
 stp q16,q17,[sp]
 ldp q16,q17,[sp,#544]
 stp q16,q17,[sp,#32]
 stp x0,x1,[sp,#64]
 stp x2,x3,[sp,#80]
 stp x4,x5,[sp,#96]
 stp x6,x7,[sp,#112]
 stp x8,x30,[sp,#128]
 stp q0,q1,[sp,#144]
 stp q2,q3,[sp,#176]
 stp q4,q5,[sp,#208]
 stp q6,q7,[sp,#240]
 bl mi_home_widget_capture_enter
 ldp x0,x1,[sp,#64]
 ldp x2,x3,[sp,#80]
 ldp x4,x5,[sp,#96]
 ldp x6,x7,[sp,#112]
 ldp x8,x30,[sp,#128]
 ldp q0,q1,[sp,#144]
 ldp q2,q3,[sp,#176]
 ldp q4,q5,[sp,#208]
 ldp q6,q7,[sp,#240]
 adrp x17,:got:mi_home_widget_capture_target
 ldr x17,[x17,:got_lo12:mi_home_widget_capture_target]
 ldr x17,[x17]
 blr x17
 stp x0,x1,[sp,#272]
 stp x2,x3,[sp,#288]
 stp x4,x5,[sp,#304]
 stp x6,x7,[sp,#320]
 stp x8,x30,[sp,#336]
 stp q0,q1,[sp,#352]
 stp q2,q3,[sp,#384]
 stp q4,q5,[sp,#416]
 stp q6,q7,[sp,#448]
 bl mi_home_widget_capture_leave
 ldp x0,x1,[sp,#272]
 ldp x2,x3,[sp,#288]
 ldp x4,x5,[sp,#304]
 ldp x6,x7,[sp,#320]
 ldp x8,x30,[sp,#336]
 ldp q0,q1,[sp,#352]
 ldp q2,q3,[sp,#384]
 ldp q4,q5,[sp,#416]
 ldp q6,q7,[sp,#448]
 add sp,sp,#512
 adrp x17,:got:mi_home_widget_capture_continue
 ldr x17,[x17,:got_lo12:mi_home_widget_capture_continue]
 ldr x17,[x17]
 mov x30,x17
 br x17
.size mi_home_widget_capture_hook,.-mi_home_widget_capture_hook
