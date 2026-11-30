package edu.cinema.security;

import jakarta.servlet.http.HttpServletRequest;

/** Trusted in-process bridge AFTER the application's service-credential filter has run.
 * Never implement this by trusting a client header or a user JWT role.
 * No bean means all /internal requests are denied.
 */
@FunctionalInterface
public interface InternalServiceAccess {
    boolean isAuthorized(HttpServletRequest request);
}
