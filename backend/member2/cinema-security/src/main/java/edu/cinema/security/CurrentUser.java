package edu.cinema.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;

public final class CurrentUser {
    private CurrentUser() { }
    public static long id() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a == null || !(a.getPrincipal() instanceof Jwt jwt)) throw new AccessDeniedException("Authentication required");
        try { return Long.parseLong(jwt.getSubject()); }
        catch (NumberFormatException e) { throw new AccessDeniedException("Invalid subject"); }
    }
    public static boolean isAdmin() {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getAuthorities().stream().anyMatch(x -> x.getAuthority().equals("ROLE_ADMIN"));
    }
    public static void requireOwner(long actualOwnerId) {
        if (id() != actualOwnerId) throw new AccessDeniedException("Order access denied");
    }
    public static void requireOwnerOrAdmin(long actualOwnerId) {
        if (!isAdmin()) requireOwner(actualOwnerId);
    }
}
