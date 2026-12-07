package com.porganization;

import static org.assertj.core.api.Assertions.assertThat;

import com.porganization.support.IntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.Environment;
import org.springframework.core.env.PropertySource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * V08: na VPS o banco nasce vazio e o Flyway aplica da V1 até a última versão, sem o baseline
 * na versão 0 que só existia por causa do schema public do Supabase. O contexto compartilhado do
 * IntegrationTest sobe num Postgres 17 novo do Testcontainers, com o application.yml real.
 */
class FlywayCleanDatabaseIT extends IntegrationTest {

    private static final Pattern VERSIONED = Pattern.compile("^V(\\d+(?:[._]\\d+)*)__.+\\.sql$");

    @Autowired
    private Environment environment;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    // V08 T1 (CA1)
    @Test
    void bancoVazioRecebeTodasAsMigracoesSemBaselineEOHibernateValida() throws Exception {
        List<String> versoesDosArquivos = versoesDasMigracoes();
        assertThat(versoesDosArquivos).as("arquivos V*.sql no classpath").isNotEmpty().contains("1");

        Integer baselines = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where type = 'BASELINE'", Integer.class);
        assertThat(baselines).as("linhas de baseline no flyway_schema_history").isZero();

        Integer linhasNaVersaoZero = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where version = '0'", Integer.class);
        assertThat(linhasNaVersaoZero).as("linhas na versão 0").isZero();

        List<String> versoesAplicadas = jdbc.queryForList("""
                select version from flyway_schema_history
                where version is not null and success
                order by installed_rank
                """, String.class);
        assertThat(versoesAplicadas)
                .as("uma linha por arquivo V*.sql, da V1 à última")
                .containsExactlyElementsOf(versoesDosArquivos);

        Integer falhas = jdbc.queryForObject(
                "select count(*) from flyway_schema_history where not success", Integer.class);
        assertThat(falhas).as("migrações com falha").isZero();

        // O contexto só chega aqui se o Hibernate validou o esquema criado pelas migrações
        assertThat(environment.getProperty("spring.jpa.hibernate.ddl-auto")).isEqualTo("validate");
        assertThat(entityManagerFactory.isOpen()).isTrue();
    }

    // V08 T2 (CA2)
    @Test
    void applicationYmlNaoTemMaisBaselineDoFlyway() throws Exception {
        List<PropertySource<?>> fontes = new YamlPropertySourceLoader()
                .load("application.yml", new ClassPathResource("application.yml"));
        assertThat(fontes).as("application.yml no classpath").isNotEmpty();

        for (PropertySource<?> fonte : fontes) {
            assertThat(fonte.containsProperty("spring.flyway.baseline-on-migrate"))
                    .as("spring.flyway.baseline-on-migrate em application.yml")
                    .isFalse();
            assertThat(fonte.containsProperty("spring.flyway.baseline-version"))
                    .as("spring.flyway.baseline-version em application.yml")
                    .isFalse();
        }
    }

    /** Versões dos arquivos V*.sql de classpath:db/migration, em ordem numérica (ex.: "1", "2", ..., "32"). */
    private static List<String> versoesDasMigracoes() throws Exception {
        Resource[] arquivos = new PathMatchingResourcePatternResolver()
                .getResources("classpath:db/migration/V*__*.sql");
        return Arrays.stream(arquivos)
                .map(Resource::getFilename)
                .filter(Objects::nonNull)
                .map(VERSIONED::matcher)
                .filter(Matcher::matches)
                .map(m -> m.group(1).replace('_', '.'))
                .distinct()
                .sorted(Comparator.comparing(FlywayCleanDatabaseIT::chaveDeOrdem))
                .toList();
    }

    private static String chaveDeOrdem(String versao) {
        StringBuilder chave = new StringBuilder();
        for (String parte : versao.split("\\.")) {
            chave.append(String.format("%010d.", Long.parseLong(parte)));
        }
        return chave.toString();
    }
}
