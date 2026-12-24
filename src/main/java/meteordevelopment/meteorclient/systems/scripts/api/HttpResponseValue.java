/*
 * This file is part of the Meteor Client distribution (https://github.com/MeteorDevelopment/meteor-client).
 * Copyright (c) Meteor Development.
 */

package meteordevelopment.meteorclient.systems.scripts.api;

import meteordevelopment.meteorclient.systems.scripts.lang.ScriptContext;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptHostValue;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptNativeFunction;
import meteordevelopment.meteorclient.systems.scripts.lang.ScriptRuntimeError;

import java.util.LinkedHashMap;
import java.util.Map;

/** Result of an {@code http.*} call. */
public final class HttpResponseValue implements ScriptHostValue {
    private final int status;
    private final String body;
    private final Map<String, String> headers;

    public HttpResponseValue(int status, String body, Map<String, String> headers) {
        this.status = status;
        this.body = body == null ? "" : body;
        this.headers = headers == null ? new LinkedHashMap<>() : headers;
    }

    @Override
    public Object getMember(String name, ScriptContext ctx) {
        return switch (name) {
            case "status", "statusCode" -> (long) status;
            case "ok", "success" -> status >= 200 && status < 300;
            case "body", "text" -> body;
            case "headers" -> new LinkedHashMap<String, Object>(headers);
            case "json" -> (ScriptNativeFunction) (args, c) -> {
                try {
                    return SystemApi.parseJson(body);
                } catch (Exception e) {
                    throw new ScriptRuntimeError("Response body is not valid JSON: " + e.getMessage());
                }
            };
            default -> throw new ScriptRuntimeError("Unknown member '" + name + "' on http response (available: status, ok, body, headers, json())");
        };
    }

    @Override
    public String scriptType() {
        return "httpResponse";
    }

    @Override
    public String scriptDisplay() {
        return "HttpResponse(" + status + ", " + body.length() + " chars)";
    }
}
