package com.pcdd.sonovel.context;

import lombok.experimental.UtilityClass;
import okhttp3.OkHttpClient;

@UtilityClass
public class HttpClientContext {

    private final InheritableThreadLocal<OkHttpClient> current = new InheritableThreadLocal<>();
    private volatile OkHttpClient defaultClient;

    public void set(OkHttpClient client) {
        defaultClient = client;
        current.set(client);
    }

    public void setGlobal(OkHttpClient client) {
        defaultClient = client;
        current.remove();
    }

    public OkHttpClient get() {
        OkHttpClient local = current.get();
        return defaultClient != null ? defaultClient : local;
    }

    public void clear() {
        current.remove();
    }

}
