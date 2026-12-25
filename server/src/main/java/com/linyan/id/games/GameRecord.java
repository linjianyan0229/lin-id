package com.linyan.id.games;

import com.fasterxml.jackson.annotation.JsonIgnore;
import java.time.OffsetDateTime;
import org.springframework.jdbc.core.DataClassRowMapper;

record GameRecord(
    String id,
    String slug,
    String nameZh,
    String nameEn,
    String summaryZh,
    String summaryEn,
    String category,
    String status,
    boolean featured,
    int sortOrder,
    String launchUrl,
    String authEndpointUrl,
    String authMode,
    @JsonIgnore String providerKeyEnc,
    String platformGameId,
    @JsonIgnore String platformSecretHash,
    String oidcClientId,
    boolean shareEmail,
    boolean requireVerifiedEmail,
    String ticketParam,
    boolean confirmExit,
    boolean allowModals,
    String frameStatus,
    String handshakeStatus,
    String lastCheckError,
    OffsetDateTime verifiedAt,
    OffsetDateTime providerVerifiedAt) {
  static final DataClassRowMapper<GameRecord> MAPPER =
      DataClassRowMapper.newInstance(GameRecord.class);

  boolean push() {
    return authEndpointUrl != null;
  }

  @Override
  public String toString() {
    return "GameRecord[" + id + "]";
  }
}
