package com.linyan.id.games;

import com.linyan.id.common.ApiException;
import java.net.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class SafeExternalUrlValidator {
  private final boolean local;

  public SafeExternalUrlValidator(@Value("${id.games.allow-local-targets:false}") boolean local) {
    this.local = local;
  }

  private static ApiException invalid() {
    return new ApiException(400, "GAME_URL_INVALID");
  }

  private boolean localHost(String host) {
    return local && ("localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host));
  }

  public URI validateUrl(String raw, boolean allowFragment) {
    return validateUrl(raw, allowFragment, 512);
  }

  void validateMediaUrl(String raw) {
    try {
      if (!"https".equalsIgnoreCase(validateUrl(raw, false, 2048).getScheme())) throw invalid();
    } catch (ApiException e) {
      throw new ApiException(400, "GAME_MEDIA_URL_INVALID");
    }
  }

  private URI validateUrl(String raw, boolean allowFragment, int maxLength) {
    if (raw == null || raw.length() > maxLength) throw invalid();
    try {
      URI uri = new URI(raw).parseServerAuthority();
      String host = uri.getHost();
      if (host == null
          || host.contains("%")
          || uri.getRawUserInfo() != null
          || uri.getPort() == 0
          || uri.getPort() > 65535
          || uri.getRawAuthority().endsWith(":")
          || (!allowFragment && uri.getRawFragment() != null)
          || !("https".equalsIgnoreCase(uri.getScheme())
              || ("http".equalsIgnoreCase(uri.getScheme()) && localHost(host)))) throw invalid();
      return assertSafeOutbound(uri);
    } catch (URISyntaxException e) {
      throw invalid();
    }
  }

  public URI assertSafeOutbound(URI uri) {
    String host = uri.getHost();
    if (host == null
        || uri.getRawUserInfo() != null
        || host.contains("%")
        || !("https".equalsIgnoreCase(uri.getScheme())
            || ("http".equalsIgnoreCase(uri.getScheme()) && localHost(host)))) throw invalid();
    try {
      for (InetAddress address : InetAddress.getAllByName(host)) {
        if (localHost(host) && address.isLoopbackAddress()) continue;
        byte[] bytes = address.getAddress();
        int first = bytes[0] & 255, second = bytes[1] & 255;
        if (address.isAnyLocalAddress()
            || address.isLoopbackAddress()
            || address.isSiteLocalAddress()
            || address.isLinkLocalAddress()
            || address.isMulticastAddress()
            || localHost(host)) throw invalid();
        if (bytes.length == 4) {
          if (first == 0
              || first >= 240
              || first == 100 && (second & 192) == 64
              || first == 198 && (second == 18 || second == 19)
              || first == 192 && second == 0 && bytes[2] == 0) throw invalid();
        } else if ((first & 224) != 32 || first == 32 && second == 2) throw invalid();
      }
      return uri;
    } catch (UnknownHostException e) {
      throw invalid();
    }
  }

  public static boolean sameOrigin(URI a, URI b) {
    return a.getHost() != null
        && b.getHost() != null
        && a.getScheme() != null
        && a.getScheme().equalsIgnoreCase(b.getScheme())
        && a.getHost().equalsIgnoreCase(b.getHost())
        && port(a) == port(b);
  }

  private static int port(URI u) {
    return u.getPort() != -1 ? u.getPort() : "https".equalsIgnoreCase(u.getScheme()) ? 443 : 80;
  }
}
