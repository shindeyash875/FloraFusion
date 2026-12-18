package com.florafusion.service;

import com.florafusion.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

/** Keeps existing customer unsubscribe links valid independently of admin automation. */
@Service
@RequiredArgsConstructor
public class SubscriptionService {
    private final UserRepository userRepository;

    @Transactional
    public boolean unsubscribeUser(String token) {
        if (token == null || token.isBlank()) return false;
        return userRepository.findByUnsubscribeToken(token.trim()).map(user -> {
            user.setMarketingConsent(false);
            user.setUnsubscribedAt(Instant.now());
            userRepository.save(user);
            return true;
        }).orElse(false);
    }
}
