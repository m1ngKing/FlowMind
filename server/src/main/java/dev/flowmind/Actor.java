package dev.flowmind;

import org.springframework.security.core.context.SecurityContextHolder;

record Actor(String id, String org, String email, String name, String organization, Role role, int revision) {
    enum Role { OWNER, ADMIN, EDITOR, VIEWER }

    static Actor current() {
        return (Actor) SecurityContextHolder.getContext().getAuthentication().getPrincipal();
    }
}
