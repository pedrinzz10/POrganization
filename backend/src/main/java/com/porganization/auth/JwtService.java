package com.porganization.auth;

import com.nimbusds.jose.jwk.ECKey;
import java.time.Clock;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Esqueleto (V01 - fase RED): serviço responsável por emitir access tokens JWT (ES256, 15 min)
 * assinados pela própria API.
 */
@Service
public class JwtService {

    // Construtor provisório para o contexto Spring subir na fase RED antes do bean ECKey existir
    @Autowired
    JwtService() {
    }

    public JwtService(ECKey signingKey, String issuer, Clock clock) {
    }

    public String issueAccessToken(UUID userId, String email) {
        throw new UnsupportedOperationException("V01 ainda não implementada");
    }
}
