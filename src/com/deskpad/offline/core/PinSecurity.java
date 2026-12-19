package com.deskpad.offline.core;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

/**
 * Salted, iterated SHA-256 PIN verification (never stores plaintext PINs).
 * Constant-time comparison prevents timing leaks.
 */
public final class PinSecurity {
    private PinSecurity() {}

    private static final int ITERATIONS = 1000;
    private static final SecureRandom RNG = new SecureRandom();
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    public static boolean isValidPin(String pin) {
        if (pin == null || pin.length() != 4) return false;
        for (int i = 0; i < 4; i++) {
            char c = pin.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        return true;
    }

    public static String generateSalt() {
        byte[] salt = new byte[16];
        RNG.nextBytes(salt);
        return toHex(salt);
    }

    public static String hashPin(String pin, String saltHex) {
        if (!isValidPin(pin) || saltHex == null || saltHex.isEmpty()) return "";
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] salt = fromHex(saltHex);
            byte[] pinBytes = pin.getBytes(StandardCharsets.UTF_8);

            md.update(salt);
            md.update((byte) ':');
            md.update(pinBytes);
            byte[] digest = md.digest();

            for (int i = 1; i < ITERATIONS; i++) {
                md.reset();
                md.update(digest);
                md.update(salt);
                digest = md.digest();
            }
            return toHex(digest);
        } catch (Exception e) {
            throw new RuntimeException("SHA-256 unavailable", e);
        }
    }

    public static boolean verifyPin(String candidatePin, String expectedHashHex, String saltHex) {
        if (!isValidPin(candidatePin)) return false;
        if (expectedHashHex == null || expectedHashHex.isEmpty() || saltHex == null || saltHex.isEmpty()) {
            return false;
        }
        String candidateHash = hashPin(candidatePin, saltHex);
        return MessageDigest.isEqual(
            fromHex(candidateHash),
            fromHex(expectedHashHex)
        );
    }

    private static String toHex(byte[] bytes) {
        char[] out = new char[bytes.length * 2];
        for (int i = 0; i < bytes.length; i++) {
            int v = bytes[i] & 0xFF;
            out[i * 2] = HEX[v >>> 4];
            out[i * 2 + 1] = HEX[v & 0x0F];
        }
        return new String(out);
    }

    private static byte[] fromHex(String hex) {
        if (hex == null || (hex.length() % 2) != 0) return new byte[0];
        int len = hex.length() / 2;
        byte[] out = new byte[len];
        for (int i = 0; i < len; i++) {
            int hi = Character.digit(hex.charAt(i * 2), 16);
            int lo = Character.digit(hex.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return new byte[0];
            out[i] = (byte) ((hi << 4) + lo);
        }
        return out;
    }
}
