package com.hemanager.motion;

import android.media.MediaDataSource;

import okhttp3.*;

import java.io.IOException;

/**
 * Seekable manual tracks. Only the current byte range is kept in memory. No bearer headers are
 * handed to Android's redirect-following HTTP player.
 */
final class AudioSource extends MediaDataSource {
    private static final int CHUNK = 512 * 1024;
    private final OkHttpClient http;
    private final Request request;
    private volatile Call call;
    private volatile boolean closed;
    private long size = -1, start;
    private byte[] bytes;

    AudioSource(OkHttpClient http, Request request) {
        this.http = http;
        this.request = request;
    }

    boolean open() throws IOException {
        return fetch(0);
    }

    private boolean fetch(long offset) throws IOException {
        long end = size < 0 ? CHUNK - 1 : Math.min(size - 1, offset + CHUNK - 1);
        Call next =
                http.newCall(
                        request.newBuilder()
                                .header("Range", "bytes=" + offset + "-" + end)
                                .build());
        call = next;
        if (closed) throw new IOException("音轨已关闭");
        try (Response r = next.execute()) {
            if (r.code() == 200 && size < 0) return false;
            String range = r.header("Content-Range", "");
            if (r.code() != 206 || !range.startsWith("bytes " + offset + "-") || r.body() == null)
                throw new IOException("音轨分段响应异常");
            long length;
            try {
                length = Long.parseLong(range.substring(range.lastIndexOf('/') + 1));
            } catch (NumberFormatException invalid) {
                throw new IOException("音轨长度异常");
            }
            if (length <= 0 || length > 512L * 1024 * 1024 || (size >= 0 && length != size))
                throw new IOException("音轨长度异常");
            end = Math.min(length - 1, end);
            if (!range.equals("bytes " + offset + "-" + end + "/" + length))
                throw new IOException("分段不一致");
            bytes = r.body().source().readByteArray(end - offset + 1);
            size = length;
            start = offset;
            return true;
        } finally {
            call = null;
        }
    }

    @Override
    public synchronized int readAt(long offset, byte[] buffer, int dest, int count)
            throws IOException {
        if (closed || offset < 0 || offset >= size) return -1;
        if (count == 0) return 0;
        if (offset < start || offset >= start + bytes.length) fetch(offset);
        int index = (int) (offset - start);
        int n = Math.min(count, bytes.length - index);
        System.arraycopy(bytes, index, buffer, dest, n);
        return n;
    }

    @Override
    public long getSize() {
        return size;
    }

    @Override
    public void close() {
        closed = true;
        Call current = call;
        if (current != null) current.cancel();
    }
}
