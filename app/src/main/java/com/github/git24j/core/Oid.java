package com.github.git24j.core;

import javax.annotation.CheckForNull;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Locale;

/**
 * An Oid is a 20 bytes array (each byte coded 32bit), or a 40 hex characters string (16 bit coded)
 */
public class Oid {
    // ligbit2 oid.h type struct git_oid_t
    public enum OidT implements IBitEnum {
        SHA1(1),
        SHA256(2)
        ;
        private final int _bit;

        OidT(int bit) {
            _bit = bit;
        }

        @Override
        public int getBit() {
            return _bit;
        }

        public static OidT valueOf(int value) {
            if(value == SHA1._bit) {
                return SHA1;
            }

            return SHA256;
        }
    }

    private static final char[] HEX_ARRAY = "0123456789abcdef".toCharArray();

    public static final int RAWSZSHA1 = 20;
    public static final int RAWSZSHA256 = 32;
    private static final byte[] ZERO_SHA1 = new byte[]{0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0};  //len is 20
    private static final byte[] ZERO_SHA256 = new byte[]{0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0};  //len is 32

    /** in case of short sha, only up to {@code eSize} bytes are effective */
    private byte[] id = new byte[RAWSZSHA256];

    public OidT type;

    static OidT detectType(byte[] bytes) {
        return bytes.length == RAWSZSHA1 ? OidT.SHA1 : OidT.SHA256;
    }

    Oid() {}

    Oid(byte[] bytes, OidT type) {
        if (bytes.length != RAWSZSHA1 && bytes.length != RAWSZSHA256) {
            throw new IllegalArgumentException("Invalid Oid data, length must be 20 for sha1 or 32 for sha256");
        }

        this.type = type;
        this.id = bytes;
    }

    // must call this with correctly len of bytes,
    // e.g. sha1, bytes.len should be 20, if bytes is sha256 oid, then the len should be 64
    @CheckForNull
    public static Oid ofNullableBytesAndCorrectlyLen(@Nullable byte[] bytes) {
        if (bytes == null) {
            return null;
        }

        return new Oid(bytes, detectType(bytes));
    }

    public static Oid of(@Nonnull byte[] bytes) {
        return new Oid(bytes, Oid.detectType(bytes));
    }

    public static Oid of(@Nonnull String hexSha, OidT type) {
        // kotlin default `String.lowercase()` use `Local.ROOT`, maybe more compatible and less err? idk, just use it
        byte[] bytes = hexStringToByteArray(hexSha.toLowerCase(Locale.ROOT));
        return new Oid(bytes, type);
    }

    private static String bytesToHex(byte[] bytes, int len) {
        int cutoffLen = Math.min(len, bytes.length);
        char[] hexChars = new char[cutoffLen * 2];
        for (int j = 0; j < cutoffLen; j++) {
            int v = bytes[j] & 0xFF;
            hexChars[j * 2] = HEX_ARRAY[v >>> 4];
            hexChars[j * 2 + 1] = HEX_ARRAY[v & 0x0F];
        }
        return new String(hexChars);
    }

    public static byte[] hexStringToByteArray(String s) {
        int len = s.length();
        byte[] data = new byte[len / 2];
        for (int i = 0; i + 1 < len; i += 2) {
            int front4 = Character.digit(s.charAt(i), 16);
            int end4 = Character.digit(s.charAt(i + 1), 16);
            if (front4 < 0 || end4 < 0) {
                throw new IllegalArgumentException("Invalid hex string: " + s);
            }
            data[i / 2] = (byte) ((front4 << 4) | end4);  // maybe faster bit_or than + ?
        }
        return data;
    }

    public byte[] getId() {
        return id;
    }

    public void setId(byte[] id) {
        this.id = id;
    }

    public boolean isEmpty() {
        return id == null || id.length == 0;
    }

    public boolean isZero() {
        return Arrays.equals(id, type == OidT.SHA1 ? ZERO_SHA1 : ZERO_SHA256);
    }

    public boolean isNullOrEmptyOrZero() {
        return isEmpty() || isZero();
    }

    public int getTypeValue() {
        return type._bit;
    }

    public void setTypeByValue(int type) {
        this.type = OidT.valueOf(type);
    }

    @Override
    public String toString() {
        return bytesToHex(id, type == OidT.SHA1 ? RAWSZSHA1 : RAWSZSHA256);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (o == null || getClass() != o.getClass()) {
            return false;
        }
        Oid oid = (Oid) o;
        return Arrays.equals(this.id, oid.id);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(id);
    }
}
