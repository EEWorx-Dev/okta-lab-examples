package com.example.orders.ops;

import java.util.Map;

/**
 * Step 16: an Okta error response. Okta answers errors as
 * {"errorCode":"E0000031","errorSummary":"Invalid search criteria.","errorId":"oae...","errorCauses":[...]};
 * keep the errorId: Okta support can find the request with it.
 */
public class OktaApiException extends RuntimeException {

    private final int status;
    private final String errorCode;
    private final String errorId;

    public OktaApiException(int status, Map<String, Object> body) {
        super("HTTP " + status + " " + get(body, "errorCode") + " " + get(body, "errorSummary") + causes(body)
            + " (errorId " + get(body, "errorId") + ")");
        this.status = status;
        this.errorCode = get(body, "errorCode");
        this.errorId = get(body, "errorId");
    }

    public int status() {
        return status;
    }

    public String errorCode() {
        return errorCode;
    }

    public String errorId() {
        return errorId;
    }

    static String get(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? "" : String.valueOf(v);
    }

    static String causes(Map<String, Object> body) {
        Object c = body == null ? null : body.get("errorCauses");
        return c instanceof java.util.List<?> l && !l.isEmpty() ? " " + l : "";
    }
}
