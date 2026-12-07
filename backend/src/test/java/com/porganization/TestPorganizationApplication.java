package com.porganization;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.jwk.Curve;
import com.nimbusds.jose.jwk.gen.ECKeyGenerator;
import org.springframework.boot.SpringApplication;

// Sobe a API localmente com um Postgres do Testcontainers: ./mvnw spring-boot:test-run
// Sem AUTH_JWT_PRIVATE_KEY no ambiente, gera uma chave EC P-256 descartável (os tokens valem só nesta execução).
public class TestPorganizationApplication {

    public static void main(String[] args) {
        defaultIfAbsent("AUTH_JWT_PRIVATE_KEY", chaveDescartavel());
        defaultIfAbsent("AUTH_ISSUER", "http://localhost:8080");
        SpringApplication.from(PorganizationApplication::main).with(TestcontainersConfiguration.class).run(args);
    }

    private static String chaveDescartavel() {
        try {
            return new ECKeyGenerator(Curve.P_256).keyID("dev-local").generate().toJSONString();
        } catch (JOSEException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void defaultIfAbsent(String name, String value) {
        if (System.getenv(name) == null && System.getProperty(name) == null) {
            System.setProperty(name, value);
        }
    }
}
