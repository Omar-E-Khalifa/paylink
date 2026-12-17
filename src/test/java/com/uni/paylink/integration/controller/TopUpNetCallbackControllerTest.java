package com.uni.paylink.integration.controller;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.uni.paylink.integration.dto.BillerStatus;
import com.uni.paylink.integration.service.BillerCallbackHandler;
import com.uni.paylink.support.DatabaseTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The HTTP end of the TopUpNet callback (US-17), with the real security chain: TopUpNet calls
 * without a user token. Payment Processing's handler is mocked.
 */
@AutoConfigureMockMvc
class TopUpNetCallbackControllerTest extends DatabaseTest {

    private static final String URL = "/api/integration/callbacks/topupnet";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private BillerCallbackHandler handler;

    @Test
    void successCallbackWithoutAUserTokenIsHandedToPaymentProcessing() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"clientRef\":\"PL-20\",\"txnId\":\"TN500001\",\"status\":\"SUCCESS\",\"errorCode\":null}"))
                .andExpect(status().isOk());

        verify(handler).onBillerResult(eq("PL-20"), argThat(r -> r.status() == BillerStatus.SUCCESS));
    }

    @Test
    void malformedCallbackIsABadRequestAndReachesNobody() throws Exception {
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"txnId\":\"TN1\",\"status\":\"SUCCESS\"}"))
                .andExpect(status().isBadRequest());

        verify(handler, never()).onBillerResult(any(), any());
    }
}
