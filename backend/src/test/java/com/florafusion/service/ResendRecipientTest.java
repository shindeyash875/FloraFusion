package com.florafusion.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.florafusion.service.email.provider.EmailProvider.EmailMessage;
import com.florafusion.service.email.provider.ResendEmailProvider;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ResendRecipientTest {
    @Test
    @SuppressWarnings("unchecked")
    void rejectedRecipientDoesNotTriggerAnotherSend() throws Exception {
        HttpClient client = mock(HttpClient.class);
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(403);
        when(response.body()).thenReturn("{\"message\":\"You can only send testing emails to your own email address\"}");
        when(client.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);

        ResendEmailProvider provider = new ResendEmailProvider(new ObjectMapper());
        ReflectionTestUtils.setField(provider, "httpClient", client);
        ReflectionTestUtils.setField(provider, "apiKey", "re_unit_test_not_a_real_key");
        ReflectionTestUtils.setField(provider, "defaultFrom", "Flora Fusion <onboarding@resend.dev>");

        var result = provider.sendEmail(new EmailMessage("customer@example.com", "Verification", "<p>Test</p>"));

        assertFalse(result.success());
        assertTrue(result.error().contains("403"));
        ArgumentCaptor<HttpRequest> request = ArgumentCaptor.forClass(HttpRequest.class);
        verify(client, times(1)).send(request.capture(), any(HttpResponse.BodyHandler.class));
        assertEquals("https://api.resend.com/emails", request.getValue().uri().toString());
        verifyNoMoreInteractions(client);
    }
}
