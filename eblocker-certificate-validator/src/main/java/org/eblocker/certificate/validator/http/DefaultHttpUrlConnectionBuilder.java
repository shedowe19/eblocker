/*
 * Copyright 2020 eBlocker Open Source UG (haftungsbeschraenkt)
 *
 * Licensed under the EUPL, Version 1.2 or - as soon they will be
 * approved by the European Commission - subsequent versions of the EUPL
 * (the "License"); You may not use this work except in compliance with
 * the License. You may obtain a copy of the License at:
 *
 *   https://joinup.ec.europa.eu/page/eupl-text-11-12
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or
 * implied. See the License for the specific language governing
 * permissions and limitations under the License.
 */
package org.eblocker.certificate.validator.http;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.MalformedURLException;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

class DefaultHttpUrlConnectionBuilder implements HttpUrlConnectionBuilder {
    private static final Logger log = LoggerFactory.getLogger(DefaultHttpUrlConnectionBuilder.class);
    private static final Pattern IPV4_LITERAL = Pattern.compile("^\\d{1,3}(\\.\\d{1,3}){3}$");

    static {
        // HttpURLConnection ignores an explicitly set Host header (needed when connecting
        // to a validated IP literal) unless this property is enabled before its class loads.
        System.setProperty("sun.net.http.allowRestrictedHeaders", "true");
    }

    private int connectionTimeout = 10000;
    private int readTimeout = 10000;
    private Long ifModifiedSince;
    private final Map<String, String> requestProperties = new HashMap<>();
    private URL url;
    private InetAddress[] resolvedAddresses = new InetAddress[0];
    private final UrlSecurityPolicy urlSecurityPolicy;

    DefaultHttpUrlConnectionBuilder() {
        this(new UrlSecurityPolicy());
    }

    DefaultHttpUrlConnectionBuilder(UrlSecurityPolicy urlSecurityPolicy) {
        this.urlSecurityPolicy = urlSecurityPolicy;
        this.requestProperties.put("Connection", "close");
    }

    public DefaultHttpUrlConnectionBuilder setConnectionTimeout(int connectionTimeout) {
        this.connectionTimeout = connectionTimeout;
        return this;
    }

    public DefaultHttpUrlConnectionBuilder setReadTimeout(int readTimeout) {
        this.readTimeout = readTimeout;
        return this;
    }

    public DefaultHttpUrlConnectionBuilder setUrl(String urlString) throws MalformedURLException {
        URL parsedUrl = new URL(urlString);
        this.resolvedAddresses = urlSecurityPolicy.resolveAllowed(parsedUrl);
        this.url = parsedUrl;
        return this;
    }

    public DefaultHttpUrlConnectionBuilder setRequestProperty(String key, String value) {
        requestProperties.put(key, value);
        return this;
    }

    public DefaultHttpUrlConnectionBuilder setIfModifiedSince(Long ifModifiedSince) {
        this.ifModifiedSince = ifModifiedSince;
        return this;
    }

    public HttpURLConnection get() throws IOException {
        return build(false);
    }

    public HttpURLConnection post(byte[] content) throws IOException {
        HttpURLConnection connection = build(true);
        OutputStream out = connection.getOutputStream();
        out.write(content);
        out.flush();
        out.close();
        return connection;
    }

    private HttpURLConnection build(boolean doOutput) throws IOException {
        if (url == null) {
            throw new IllegalStateException("url not set");
        }
        if (resolvedAddresses.length <= 1) {
            return openConnection(url, false, doOutput);
        }
        return connectWithFallback(doOutput);
    }

    private HttpURLConnection connectWithFallback(boolean doOutput) throws IOException {
        IOException lastException = null;
        for (InetAddress address : orderAddresses(resolvedAddresses)) {
            HttpURLConnection connection = null;
            try {
                URL targetUrl = buildConnectionUrl(url, address);
                connection = openConnection(targetUrl, true, doOutput);
                connection.connect();
                return connection;
            } catch (IOException e) {
                if (connection != null) {
                    connection.disconnect();
                }
                if (e instanceof SSLException) {
                    // Certificate/hostname verification failures are not address-specific.
                    throw e;
                }
                lastException = e;
                log.debug("connecting to {} ({}) failed: {}", url.getHost(), address.getHostAddress(), e.getMessage());
            }
        }
        if (lastException != null) {
            throw lastException;
        }
        throw new IOException("no resolved addresses for " + url);
    }

    private HttpURLConnection openConnection(URL targetUrl, boolean rewriteHost, boolean doOutput) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) targetUrl.openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(connectionTimeout);
        connection.setReadTimeout(readTimeout);
        if (ifModifiedSince != null) {
            connection.setIfModifiedSince(ifModifiedSince);
        }
        if (rewriteHost) {
            if (!requestProperties.containsKey("Host")) {
                connection.setRequestProperty("Host", buildHostHeader(url));
            }
            if (connection instanceof HttpsURLConnection) {
                configureHttps((HttpsURLConnection) connection);
            }
        }
        requestProperties.forEach(connection::setRequestProperty);
        if (doOutput) {
            connection.setDoOutput(true);
        }
        return connection;
    }

    private void configureHttps(HttpsURLConnection connection) {
        String originalHost = stripBrackets(url.getHost());
        if (isIpLiteral(originalHost)) {
            return;
        }
        // The socket connects to a validated IP literal, so HTTPS SNI and JSSE's
        // HTTPS endpoint identification must be configured explicitly for the original host.
        connection.setSSLSocketFactory(new SniSslSocketFactory(HttpsURLConnection.getDefaultSSLSocketFactory(), originalHost));
    }

    private static URL buildConnectionUrl(URL original, InetAddress address) throws MalformedURLException {
        String literalHost = address.getHostAddress();
        if (literalHost.indexOf(':') >= 0) {
            literalHost = "[" + literalHost + "]";
        }
        StringBuilder sb = new StringBuilder();
        sb.append(original.getProtocol()).append("://");
        if (original.getUserInfo() != null) {
            sb.append(original.getUserInfo()).append('@');
        }
        sb.append(literalHost);
        if (original.getPort() != -1) {
            sb.append(':').append(original.getPort());
        }
        String file = original.getFile();
        sb.append(file == null || file.isEmpty() ? "/" : file);
        if (original.getRef() != null) {
            sb.append('#').append(original.getRef());
        }
        return new URL(sb.toString());
    }

    private static String buildHostHeader(URL original) {
        String host = stripBrackets(original.getHost());
        if (host.indexOf(':') >= 0) {
            host = "[" + host + "]";
        }
        if (original.getPort() != -1) {
            host += ":" + original.getPort();
        }
        return host;
    }

    private static String stripBrackets(String host) {
        if (host != null && host.startsWith("[") && host.endsWith("]")) {
            return host.substring(1, host.length() - 1);
        }
        return host;
    }

    private static boolean isIpLiteral(String host) {
        return host != null && (host.indexOf(':') >= 0 || IPV4_LITERAL.matcher(host).matches());
    }

    static List<InetAddress> orderAddresses(InetAddress[] addresses) {
        List<InetAddress> ipv4 = new ArrayList<>();
        List<InetAddress> other = new ArrayList<>();
        Set<InetAddress> seen = new HashSet<>();
        if (addresses != null) {
            for (InetAddress address : addresses) {
                if (address == null || !seen.add(address)) {
                    continue;
                }
                if (address instanceof Inet4Address) {
                    ipv4.add(address);
                } else {
                    other.add(address);
                }
            }
        }
        List<InetAddress> ordered = new ArrayList<>(ipv4.size() + other.size());
        ordered.addAll(ipv4);
        ordered.addAll(other);
        return ordered;
    }

    private static final class SniSslSocketFactory extends SSLSocketFactory {
        private final SSLSocketFactory delegate;
        private final String serverName;

        private SniSslSocketFactory(SSLSocketFactory delegate, String serverName) {
            this.delegate = delegate;
            this.serverName = serverName;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket() {
            // HttpsClient connects the plain socket and then wraps it via
            // createSocket(Socket, host, port, autoClose) below.
            return new Socket();
        }

        @Override
        public Socket createSocket(Socket socket, String host, int port, boolean autoClose) throws IOException {
            return configure((SSLSocket) delegate.createSocket(socket, serverName, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return configure((SSLSocket) delegate.createSocket(serverName, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return configure((SSLSocket) delegate.createSocket(serverName, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return configure((SSLSocket) delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return configure((SSLSocket) delegate.createSocket(address, port, localAddress, localPort));
        }

        @Override
        public Socket createSocket(Socket socket, InputStream consumed, boolean autoClose) throws IOException {
            return configure((SSLSocket) delegate.createSocket(socket, consumed, autoClose));
        }

        private SSLSocket configure(SSLSocket socket) {
            SSLParameters parameters = socket.getSSLParameters();
            parameters.setServerNames(List.of(new SNIHostName(serverName)));
            parameters.setEndpointIdentificationAlgorithm("HTTPS");
            socket.setSSLParameters(parameters);
            return socket;
        }
    }
}
