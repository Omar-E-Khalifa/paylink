package com.uni.paylink.integration.service;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;

/**
 * Sends one request to a biller and says which of three things happened. The difference
 * matters for money (brief 2.5): only UNREACHABLE proves the biller never got the payment.
 */
final class BillerHttp {

    enum Outcome {
        /** The biller answered with a status code and a body. */
        ANSWERED,
        /** The connection was never made, so the request was never sent: safe to fail. */
        UNREACHABLE,
        /** Sent, but no answer in time or the connection broke: the money may have moved. */
        NO_ANSWER
    }

    record Reply(Outcome outcome, int status, String body) {
        boolean answered() {
            return outcome == Outcome.ANSWERED;
        }
    }

    private BillerHttp() {
    }

    static Reply send(HttpClient client, HttpRequest request) {
        try {
            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
            return new Reply(Outcome.ANSWERED, response.statusCode(), response.body());
        } catch (HttpConnectTimeoutException | ConnectException e) {
            return new Reply(Outcome.UNREACHABLE, 0, "");
        } catch (HttpTimeoutException e) {
            return new Reply(Outcome.NO_ANSWER, 0, "");
        } catch (IOException e) {
            return new Reply(Outcome.NO_ANSWER, 0, "");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Reply(Outcome.NO_ANSWER, 0, "");
        }
    }

    /** One URL path segment, e.g. a meter number, safely encoded. */
    static String segment(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
