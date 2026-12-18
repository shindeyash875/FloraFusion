package com.florafusion.service;

import com.florafusion.entity.User;
import com.florafusion.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SubscriptionServiceTest {
    @Mock private UserRepository userRepository;
    @InjectMocks private SubscriptionService service;

    @Test
    void rejectsMissingTokensWithoutLookingUpUsers() {
        assertFalse(service.unsubscribeUser(null));
        assertFalse(service.unsubscribeUser("  "));
        verifyNoInteractions(userRepository);
    }

    @Test
    void rejectsUnknownTokensWithoutUpdatingUsers() {
        when(userRepository.findByUnsubscribeToken("unknown")).thenReturn(Optional.empty());
        assertFalse(service.unsubscribeUser("unknown"));
        verify(userRepository, never()).save(any());
    }

    @Test
    void existingUnsubscribeLinksStillRevokeConsent() {
        User user = User.builder().marketingConsent(true).build();
        when(userRepository.findByUnsubscribeToken("existing-token")).thenReturn(Optional.of(user));
        assertTrue(service.unsubscribeUser(" existing-token "));
        assertFalse(user.isMarketingConsent());
        assertNotNull(user.getUnsubscribedAt());
        verify(userRepository).save(user);
    }
}
