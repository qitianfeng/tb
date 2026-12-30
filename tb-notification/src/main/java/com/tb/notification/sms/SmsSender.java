package com.tb.notification.sms;

public interface SmsSender {
    void send(SmsCommand command);
}
