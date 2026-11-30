package cn.jjq.cinema.schedule.integration;

/** Optional bridge to a real security component. Never derive ADMIN from request-supplied identity headers. */
public interface AdminIdentityPort {
    boolean isAuthenticatedAdmin();
}
