.text
.global mi_home_guard_hook
.hidden mi_home_guard_hook
.hidden mi_home_guard_original
.type mi_home_guard_hook,%function
mi_home_guard_hook:
    b mi_home_guard_reclaim
.size mi_home_guard_hook,.-mi_home_guard_hook
.section .note.GNU-stack,"",%progbits
