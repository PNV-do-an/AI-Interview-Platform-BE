package com.aiinterview.platform.service.payment;

import com.aiinterview.platform.model.entity.User;

public interface AiCreditService {
    int getBalance(User user);
    long getBalanceMicro(User user);
    void purchasePackage(User user, Long packageId);
    void purchasePackage(User user, Long packageId, String idempotencyKey);
    boolean useCredit(User user, String difficulty);
    int getTodayUsage(User user);
}
