package com.logistics.platform.service;

import java.util.Map;

public interface NotificationService {

    void sendEmail(String to, String subject, String body);

    void sendTemplateEmail(String to, String subject, String template, Map<String, Object> model);
}
