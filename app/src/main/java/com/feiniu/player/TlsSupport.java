package com.feiniu.player;

import android.content.Context;
import android.content.SharedPreferences;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * fnOS serves its web UI over HTTPS with a self-signed certificate (subject "fnOS"), which normal
 * Android TLS validation rejects. We keep normal validation for CA-signed certificates and add a
 * trust-on-first-use exception for single self-signed certificates: the SHA-256 fingerprint is
 * pinned per host on first use, so a later certificate change is rejected.
 */
public final class TlsSupport {
    private static final String PREFS = "feiniu_tls_pins";
    private static boolean installed;

    private TlsSupport() {
    }

    public static synchronized void install(Context context) {
        if (installed) {
            return;
        }
        installed = true;
        final Context appContext = context.getApplicationContext();
        final HostnameVerifier systemVerifier = HttpsURLConnection.getDefaultHostnameVerifier();
        try {
            final X509TrustManager systemTrust = findSystemTrustManager();
            final X509TrustManager trustManager = new X509TrustManager() {
                @Override
                public void checkClientTrusted(X509Certificate[] chain, String authType)
                        throws CertificateException {
                    systemTrust.checkClientTrusted(chain, authType);
                }

                @Override
                public void checkServerTrusted(X509Certificate[] chain, String authType)
                        throws CertificateException {
                    try {
                        systemTrust.checkServerTrusted(chain, authType);
                    } catch (CertificateException original) {
                        if (!isSingleSelfSigned(chain)) {
                            throw original;
                        }
                        // Self-signed NAS certificate: allowed here, pinned by the hostname verifier.
                    }
                }

                @Override
                public X509Certificate[] getAcceptedIssuers() {
                    return systemTrust.getAcceptedIssuers();
                }
            };
            SSLContext sslContext = SSLContext.getInstance("TLS");
            sslContext.init(null, new TrustManager[]{trustManager}, new SecureRandom());
            final SSLSocketFactory socketFactory = sslContext.getSocketFactory();

            HttpsURLConnection.setDefaultSSLSocketFactory(socketFactory);
            HttpsURLConnection.setDefaultHostnameVerifier(new HostnameVerifier() {
                @Override
                public boolean verify(String hostname, SSLSession session) {
                    try {
                        if (systemVerifier.verify(hostname, session)) {
                            return true;
                        }
                        Certificate[] certificates = session.getPeerCertificates();
                        if (certificates == null || certificates.length != 1
                                || !(certificates[0] instanceof X509Certificate)) {
                            return false;
                        }
                        X509Certificate cert = (X509Certificate) certificates[0];
                        if (!isSelfSigned(cert)) {
                            return false;
                        }
                        String fingerprint = sha256(cert.getEncoded());
                        SharedPreferences prefs = appContext.getSharedPreferences(PREFS,
                                Context.MODE_PRIVATE);
                        String key = "pin_" + hostname;
                        String pinned = prefs.getString(key, "");
                        if (pinned.isEmpty()) {
                            prefs.edit().putString(key, fingerprint).commit();
                            return true;
                        }
                        return pinned.equals(fingerprint);
                    } catch (Exception e) {
                        return false;
                    }
                }
            });
        } catch (Exception e) {
            // If the custom context cannot be created, fall back to the platform defaults.
            installed = false;
        }
    }

    private static X509TrustManager findSystemTrustManager() throws Exception {
        javax.net.ssl.TrustManagerFactory factory = javax.net.ssl.TrustManagerFactory
                .getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm());
        factory.init((java.security.KeyStore) null);
        for (TrustManager manager : factory.getTrustManagers()) {
            if (manager instanceof X509TrustManager) {
                return (X509TrustManager) manager;
            }
        }
        throw new IllegalStateException("No system X509TrustManager");
    }

    private static boolean isSingleSelfSigned(X509Certificate[] chain) {
        return chain != null && chain.length == 1 && isSelfSigned(chain[0]);
    }

    private static boolean isSelfSigned(X509Certificate cert) {
        return cert.getSubjectX500Principal().equals(cert.getIssuerX500Principal());
    }

    private static String sha256(byte[] data) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] bytes = digest.digest(data);
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
