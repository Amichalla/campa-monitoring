package in.gov.campa.monitoring.service;

import java.util.Collection;

import in.gov.campa.monitoring.jpa.AppUser;

public interface NotificationService {

    void notifyUser(AppUser user, String title, String body, String url);

    void notifyUsers(Collection<AppUser> users, String title, String body, String url);

    /** Portal notification with the trigger, State/UT and Monitoring Entity it relates to. */
    void notifyEvent(Collection<AppUser> users, String eventType, String title, String body, String url, String stateName,
            String entityName);

    void broadcast(String title, String body, String url);
}
