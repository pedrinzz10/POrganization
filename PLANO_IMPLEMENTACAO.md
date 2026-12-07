# Plano de implementação: POrganization

Plano para o Pedro executar no Claude Code local, no repositório `pedrinzz10/POrganization` (monorepo `backend/` + `frontend/`). O plano é uma lista de **specs em JSON**: cada spec é uma entrega pequena e verificável, com ação, arquivos, story, status, critérios de aceite e os testes que provam cada critério.

## 1. Stack e convenções

| Item | Decisão |
|---|---|
| Backend | Java 21, Spring Boot 4.x (última estável, starters modulares), Spring Web MVC, Validation, Data JPA, Flyway (`spring-boot-starter-flyway` + `flyway-database-postgresql`), Security (OAuth2 Resource Server), Actuator; Jackson 3 com `BigDecimal` serializado como string |
| Banco | Postgres 17 em container (`porg-postgres`) no Docker Compose da VPS, sem porta publicada; migrações versionadas com Flyway em `backend/src/main/resources/db/migration` |
| Segurança do banco | banco só na rede interna do compose; toda tabela do schema `public` segue com RLS ativo e sem policies (herança da etapa 1), e a API conecta como dona das tabelas, sem ser afetada |
| Auth | login próprio da API (`/api/auth/*`): senha com bcrypt, access token JWT ES256 de 15 min assinado pela API (`AUTH_JWT_PRIVATE_KEY`, issuer `AUTH_ISSUER`, audience `authenticated`), refresh token opaco de 30 dias com rotação; o `sub` é o `user_id` |
| Frontend | Angular 21+ (última estável), standalone components, zoneless, signals, roteamento com lazy loading, Angular Material + CDK; arquivos com sufixo de tipo (`.component.ts`, `.service.ts`) |
| Deploy | Angular na Vercel; API Spring + Postgres em Docker Compose na VPS da Hostinger, atrás do Traefik existente (`https://porg-api.lynxpdv.cloud`), publicados pelo job `deploy` do `backend.yml`; jobs com `@Scheduled` dentro da API; backup diário com `restic` (V10). Até a etapa 9: Render e Supabase |
| Testes backend | JUnit 5 + AssertJ + Mockito (unitário); `@SpringBootTest`/`@DataJpaTest` + Testcontainers Postgres + MockMvc (integração); GreenMail (e-mail) e WireMock (APIs externas) |
| Testes frontend | Vitest (runner padrão do Angular CLI) com TestBed (componente/serviço), timers com `vi.useFakeTimers()` em vez de `fakeAsync`; Playwright (e2e) |
| Dinheiro | `BigDecimal` no Java, `NUMERIC(14,2)` no banco, arredondamento `HALF_EVEN` só quando necessário (parcelas) |
| Datas | `LocalDate`/`LocalTime`/`OffsetDateTime`; fuso do usuário padrão `America/Sao_Paulo` |
| Multiusuário | toda tabela de dados tem `user_id uuid not null`; todo repositório filtra por usuário; acesso a registro de outro usuário responde **404** |

Pacotes do backend: `com.porganization.{config,security,auth,common,commitments,studies,finance,tasks,notifications,integrations,today}`.
Pastas do frontend: `frontend/src/app/{core,shared,layout,features/{auth,today,commitments,studies,finance,settings}}`.

## 2. Esquema da spec

Cada spec é um objeto JSON com estes campos:

```json
{
  "id": "C02",
  "etapa": "2-compromissos",
  "titulo": "API de criação rápida e CRUD de compromissos",
  "acao": "O que o Claude Code deve fazer, em uma ou duas frases imperativas.",
  "story": "Como Pedro, quero ... para ...",
  "arquivos": ["caminho/relativo/ao/repo (criar ou alterar)"],
  "dependencias": ["C01"],
  "conceito_angular": "Só em specs de frontend: o conceito do Angular que a spec introduz, explicado em uma frase.",
  "status": "concluida",
  "criterios_de_aceite": [
    { "id": "CA1", "descricao": "Comportamento observável e verificável." }
  ],
  "testes_dos_criterios": [
    {
      "id": "T1",
      "criterio": "CA1",
      "tipo": "unitario | integracao | componente | e2e",
      "arquivo": "caminho do arquivo de teste",
      "cenario": "Dado ... quando ... então ..."
    }
  ]
}
```

Regras:

- `status` segue o ciclo `pendente` → `em_andamento` → `em_revisao` → `concluida`; use `bloqueada` com uma nota quando depender de algo externo. Todas começam em `pendente`.
- Todo critério tem pelo menos um teste em `testes_dos_criterios` apontando para ele pelo campo `criterio`.
- `arquivos` é a melhor previsão; o Claude Code pode criar arquivos auxiliares, mas deve citar os que fugirem da lista no PR.
- `dependencias` diz o que precisa estar `concluida` antes. Dentro de cada etapa a ordem das specs já respeita as dependências.
- Uma spec = um branch = um PR pequeno.

## 3. Como usar com o Claude Code

1. O arquivo `specs.json` na raiz reúne todas as specs deste plano (gerado a partir dos blocos JSON abaixo; ao mudar uma spec aqui, regenere-o). Opcionalmente, extraia cada spec para `specs/<etapa>/<id>.json` e crie `specs/README.md` com este esquema.
2. Para cada spec, na ordem, use um prompt como:
   > Implemente a spec `specs/2-compromissos/C02.json`. Mude o status para `em_andamento`, escreva primeiro os testes de `testes_dos_criterios`, depois o código até todos passarem. No final, rode `./mvnw verify` e/ou `npm test`, marque `em_revisao` e me explique o conceito Angular da spec, se houver.
3. Depois de revisar e fazer merge, mude o status para `concluida`.

## 4. Specs

### Etapa 1: Base

```json
[
  {
    "id": "B01",
    "etapa": "1-base",
    "titulo": "Estrutura do monorepo",
    "acao": "Criar a estrutura backend/ e frontend/, .gitignore unificado, .editorconfig, pasta specs/ e README inicial com visão do projeto.",
    "story": "Como Pedro, quero um monorepo organizado para evoluir API e frontend no mesmo repositório.",
    "arquivos": [".gitignore", ".editorconfig", "README.md", "backend/.gitkeep", "frontend/.gitkeep", "specs/README.md"],
    "dependencias": [],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "As pastas backend/, frontend/ e specs/ existem na raiz." },
      { "id": "CA2", "descricao": ".gitignore ignora target/, node_modules/, dist/, .angular/, .env e arquivos de IDE." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "scripts/check-structure.sh", "cenario": "Dado o repositório clonado, quando o script roda, então sai com código 0 se as três pastas existem." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "scripts/check-structure.sh", "cenario": "Dado um arquivo .env e backend/target/x criados, quando `git check-ignore` roda neles, então ambos são ignorados." }
    ]
  },
  {
    "id": "B13",
    "etapa": "1-base",
    "titulo": "Proteção contra vazamento de segredos",
    "acao": "Criar camadas contra commit de segredos no repositório público: scripts/check-secrets.sh (chaves sb_secret_, JWT com role service_role, chaves privadas, URL de banco com senha, senha literal em application*.yml, arquivos proibidos como .env/.pem/.key/.p12/.jks, e variáveis sensíveis com valor no .env.example), hook pre-commit versionado em .githooks (check-secrets nos arquivos staged + gitleaks quando instalado) ativado por scripts/setup-dev.sh, .gitleaks.toml com regras do Supabase, workflow de CI 'segredos' (check-secrets + gitleaks no histórico inteiro), SECURITY.md com o procedimento de rotação, e no GitHub: secret scanning, push protection e ruleset da main (só via PR, sem force push nem exclusão).",
    "story": "Como Pedro, quero várias barreiras impedindo que senhas e chaves cheguem ao repositório público, e um procedimento claro se algo vazar.",
    "arquivos": ["scripts/check-secrets.sh", "scripts/test-check-secrets.sh", "scripts/setup-dev.sh", "scripts/check-github-security.sh", ".githooks/pre-commit", ".gitleaks.toml", ".github/workflows/secrets.yml", "SECURITY.md", "README.md"],
    "dependencias": ["B01"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "check-secrets.sh falha para sb_secret_, JWT service_role, chave privada, URL de banco com senha, senha literal em application*.yml e arquivo proibido rastreado; passa para sb_publishable_, JWT anon e ${VAR}. A saída nunca imprime o segredo inteiro." },
      { "id": "CA2", "descricao": "No .env.example, variáveis com nome sensível (PASSWORD, SECRET, TOKEN, PRIVATE, _KEY) ficam sem valor." },
      { "id": "CA3", "descricao": "Com o hook ativo, commit com segredo staged é bloqueado e commit limpo passa." },
      { "id": "CA4", "descricao": "O check 'segredos' roda em todo push e PR, com check-secrets, os testes dele e gitleaks no histórico inteiro." },
      { "id": "CA5", "descricao": "O repositório tem secret scanning e push protection ativos, e a main só recebe mudanças por PR, sem force push nem exclusão." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "scripts/test-check-secrets.sh", "cenario": "Dado fixtures geradas em tempo de execução (para o próprio repositório não conter segredos falsos), quando check-secrets roda em cada uma, então falha nas 6 proibidas, passa nas 3 permitidas e a saída não contém o valor completo." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "scripts/test-check-secrets.sh", "cenario": "Dado .env.example com DB_PASSWORD=abc, então falha; com DB_PASSWORD= e DB_URL=jdbc:postgresql://localhost:5432/app, então passa." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "scripts/test-check-secrets.sh", "cenario": "Dado um repositório git temporário com core.hooksPath=.githooks, quando commita um arquivo com sb_secret_, então o commit falha e não existe; com um arquivo limpo, então o commit é criado." },
      { "id": "T4", "criterio": "CA4", "tipo": "integracao", "arquivo": ".github/workflows/secrets.yml", "cenario": "Dado o PR desta spec, então o check 'segredos' termina com success." },
      { "id": "T5", "criterio": "CA5", "tipo": "integracao", "arquivo": "scripts/check-github-security.sh", "cenario": "Dado gh autenticado, quando o script consulta a API do repositório, então secret scanning e push protection estão enabled e existe ruleset ativo na main com pull_request, non_fast_forward e deletion." }
    ]
  },
  {
    "id": "B02",
    "etapa": "1-base",
    "titulo": "Esqueleto da API Spring Boot com health check",
    "acao": "Gerar o projeto Spring Boot 4.x em backend/ pelo Spring Initializr (Maven wrapper, Java 21) com Web MVC, Validation, Data JPA, Flyway, PostgreSQL, Security, OAuth2 Resource Server, Actuator e Testcontainers, usando os starters modulares do Boot 4 (ex.: spring-boot-starter-flyway + flyway-database-postgresql, pois só flyway-core não é mais autoconfigurado; starters de teste separados para MockMvc, Data JPA e Security; testcontainers-postgresql); expor GET /api/health público; no Actuator expor só health e usar management.endpoint.env.show-values=never e configprops.show-values=never para nenhum segredo aparecer em endpoint ou log.",
    "story": "Como Pedro, quero uma API que sobe localmente e responde um health check para validar o setup.",
    "arquivos": ["backend/pom.xml", "backend/mvnw", "backend/src/main/java/com/porganization/PorganizationApplication.java", "backend/src/main/java/com/porganization/common/HealthController.java", "backend/src/main/resources/application.yml", "backend/src/main/java/com/porganization/security/SecurityConfig.java", "backend/src/test/java/com/porganization/TestcontainersConfiguration.java"],
    "dependencias": ["B01"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "`./mvnw verify` passa em máquina limpa com Docker disponível." },
      { "id": "CA2", "descricao": "GET /api/health responde 200 com {\"status\":\"UP\"} sem autenticação." },
      { "id": "CA3", "descricao": "O Actuator expõe só /actuator/health; /actuator/env e /actuator/configprops não são acessíveis sem autenticação." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/PorganizationApplicationTests.java", "cenario": "Dado o contexto Spring com Postgres do Testcontainers, quando a aplicação inicia, então o contexto carrega sem erro." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/common/HealthControllerTest.java", "cenario": "Dado nenhum token, quando GET /api/health, então status 200 e body.status == UP." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/common/HealthControllerTest.java", "cenario": "Dado nenhum token, quando GET /actuator/health, então 200; quando GET /actuator/env ou /actuator/configprops, então não é 200." }
    ]
  },
  {
    "id": "B03",
    "etapa": "1-base",
    "titulo": "Conexão com Supabase Postgres e Flyway",
    "acao": "Configurar perfis dev/test/prod com datasource por variáveis de ambiente (DB_URL, DB_USER, DB_PASSWORD); no perfil dev ler o .env da raiz com spring.config.import=optional:file:../.env[.properties]; Flyway habilitado, ddl-auto=validate, e a migração V1 com a tabela user_settings (user_id uuid PK, email text null, timezone text not null default 'America/Sao_Paulo', created_at). Toda tabela criada no schema public (inclusive flyway_schema_history, a partir da V1) deve ter RLS ativo sem policies (`alter table ... enable row level security`), para a Data API do Supabase (anon key exposta no frontend) não ler nem gravar nada; o backend conecta como postgres e não é afetado. Localmente e em produção usar o session pooler do Supabase (porta 5432), pois a conexão direta é só IPv6. Criar classe base de teste com Testcontainers reutilizável, usando a imagem postgres na mesma versão major do projeto Supabase (17 em projetos novos).",
    "story": "Como Pedro, quero que o esquema do banco seja versionado e aplicado automaticamente no Supabase.",
    "arquivos": ["backend/src/main/resources/application.yml", "backend/src/main/resources/application-dev.yml", "backend/src/main/resources/application-prod.yml", "backend/src/main/resources/db/migration/V1__user_settings.sql", "backend/src/test/java/com/porganization/support/IntegrationTest.java", ".env.example", "backend/src/main/resources/db/migration/afterMigrate.sql", "backend/src/main/java/com/porganization/settings/UserSettings.java", "backend/src/main/java/com/porganization/settings/UserSettingsRepository.java"],
    "dependencias": ["B02", "B13"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Ao subir, o Flyway aplica V1 e a tabela user_settings existe." },
      { "id": "CA2", "descricao": "Nenhuma credencial fica no código; .env.example lista todas as variáveis." },
      { "id": "CA3", "descricao": "Hibernate valida o esquema (ddl-auto=validate) e falha se entidade e tabela divergirem." },
      { "id": "CA4", "descricao": "Todas as tabelas do schema public têm RLS ativo, inclusive as criadas por migrações futuras." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/support/FlywayMigrationTest.java", "cenario": "Dado o Postgres do Testcontainers, quando o contexto sobe, então flyway_schema_history tem V1 com success=true e information_schema contém user_settings." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "scripts/check-secrets.sh", "cenario": "Dado o repositório, quando scripts/check-secrets.sh (B13) roda, então não há senha literal em application*.yml nem valor em variável sensível do .env.example." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/PorganizationApplicationTests.java", "cenario": "Dado ddl-auto=validate no perfil test, quando o contexto sobe com todas as migrações, então não há SchemaManagementException." },
      { "id": "T4", "criterio": "CA4", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/support/RowLevelSecurityTest.java", "cenario": "Dado todas as migrações aplicadas, quando consulta pg_class.relrowsecurity das tabelas do schema public, então todas são true (o teste roda em toda spec e barra migração nova sem RLS)." },
      { "id": "T5", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/support/SchemaValidationTest.java", "cenario": "Dado o banco migrado e uma entidade mapeando user_settings com uma coluna que não existe, quando o Hibernate sobe com ddl-auto=validate, então a inicialização falha com SchemaManagementException citando a coluna." }
    ]
  },
  {
    "id": "B04",
    "etapa": "1-base",
    "titulo": "Validação do JWT do Supabase e usuário atual",
    "acao": "Configurar Spring Security como resource server validando o JWT do Supabase pelo JWKS (SUPABASE_JWKS_URI = https://<ref>.supabase.co/auth/v1/.well-known/jwks.json), issuer (SUPABASE_ISSUER = https://<ref>.supabase.co/auth/v1) e audience 'authenticated'; pré-requisito: ativar as JWT Signing Keys assimétricas (ES256) no projeto Supabase, pois com a chave legada HS256 o JWKS não publica chaves; liberar só /api/health e /actuator/health; criar CurrentUser (resolver de argumento) que devolve o UUID do claim sub; configurar CORS para a origem do frontend (FRONTEND_ORIGIN) e GET /api/me, que no primeiro acesso cria user_settings com o email do claim email e o timezone padrão (upsert).",
    "story": "Como Pedro, quero que só eu, logado pelo Supabase, acesse meus dados pela API.",
    "arquivos": ["backend/src/main/java/com/porganization/security/SecurityConfig.java", "backend/src/main/java/com/porganization/security/CurrentUser.java", "backend/src/main/java/com/porganization/security/CurrentUserArgumentResolver.java", "backend/src/main/java/com/porganization/security/MeController.java", "backend/src/main/resources/application.yml", ".env.example"],
    "dependencias": ["B03"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Requisição sem token ou com token inválido/expirado em /api/** responde 401." },
      { "id": "CA2", "descricao": "Com token válido, GET /api/me devolve o userId igual ao sub do token." },
      { "id": "CA3", "descricao": "Preflight CORS da origem configurada é aceito; de outra origem é recusado." },
      { "id": "CA4", "descricao": "Token com issuer ou audience diferente do configurado responde 401." },
      { "id": "CA5", "descricao": "O primeiro GET /api/me cria user_settings com o email do token; os seguintes não duplicam." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/security/SecurityConfigTest.java", "cenario": "Dado nenhum token e depois um token com exp no passado, quando GET /api/me, então 401 nos dois casos." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/security/MeControllerTest.java", "cenario": "Dado MockMvc com jwt().jwt(j -> j.subject(uuid)), quando GET /api/me, então body.userId == uuid." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/security/CorsTest.java", "cenario": "Dado OPTIONS com Origin igual a FRONTEND_ORIGIN, então Access-Control-Allow-Origin presente; com Origin http://evil.test, então 403." },
      { "id": "T4", "criterio": "CA4", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/security/SecurityConfigTest.java", "cenario": "Dado JwtDecoder da aplicação apontando para um JWKS de teste, quando chega token assinado com iss 'https://outro.supabase.co/auth/v1' ou aud 'anon', então 401; com iss e aud corretos, então 200." },
      { "id": "T5", "criterio": "CA5", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/security/MeControllerTest.java", "cenario": "Dado jwt com sub=uuid e claim email 'pedro@teste.com', quando GET /api/me duas vezes, então user_settings tem 1 linha com esse email e timezone America/Sao_Paulo." }
    ]
  },
  {
    "id": "B05",
    "etapa": "1-base",
    "titulo": "Padrão de erros da API",
    "acao": "Criar @RestControllerAdvice que devolve ProblemDetail (RFC 9457) para validação (400 com lista de campos), NotFoundException (404) e erro inesperado (500 sem stack trace). Criar a exceção NotFoundException usada por todos os módulos.",
    "story": "Como Pedro, quero erros previsíveis da API para o frontend mostrar mensagens claras.",
    "arquivos": ["backend/src/main/java/com/porganization/common/GlobalExceptionHandler.java", "backend/src/main/java/com/porganization/common/NotFoundException.java"],
    "dependencias": ["B04"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Body inválido em qualquer endpoint devolve 400 com errors[{field,message}]." },
      { "id": "CA2", "descricao": "NotFoundException vira 404 com title 'Não encontrado'." },
      { "id": "CA3", "descricao": "Exceção não tratada vira 500 sem expor stack trace ou mensagem interna." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/common/GlobalExceptionHandlerTest.java", "cenario": "Dado um controller de teste com @Valid DTO, quando POST com campo obrigatório vazio, então 400 e errors contém o campo." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/common/GlobalExceptionHandlerTest.java", "cenario": "Dado endpoint que lança NotFoundException, então 404 e title correto." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/common/GlobalExceptionHandlerTest.java", "cenario": "Dado endpoint que lança RuntimeException('segredo'), então 500 e o body não contém 'segredo'." }
    ]
  },
  {
    "id": "B06",
    "etapa": "1-base",
    "titulo": "Esqueleto do Angular",
    "acao": "Gerar o app Angular em frontend/ com `ng new` (Angular 21+: standalone, zoneless e Vitest por padrão; SCSS, roteamento), adicionar Angular Material, criar os environments com `ng generate environments` (apiUrl, supabaseUrl, supabaseKey com a publishable key sb_publishable_, que é pública por design; nunca a secret key) e registrar o locale pt-BR em app.config.ts. Manter a convenção de nomes com sufixo usada nas specs: configurar os schematics em angular.json para gerar com sufixo de tipo (component, service, guard, interceptor, pipe) e renomear app.ts para app.component.ts (classe AppComponent).",
    "story": "Como Pedro, quero um frontend Angular rodando localmente para começar as telas.",
    "arquivos": ["frontend/package.json", "frontend/angular.json", "frontend/src/main.ts", "frontend/src/app/app.config.ts", "frontend/src/app/app.routes.ts", "frontend/src/app/app.component.ts", "frontend/src/environments/environment.ts", "frontend/src/environments/environment.development.ts"],
    "dependencias": ["B01"],
    "conceito_angular": "Standalone components e app.config.ts: o app é montado por providers (roteador, HttpClient, locale) declarados num único lugar, sem NgModule.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "`npm start` sobe o app e `npm test` e `npm run build` passam." },
      { "id": "CA2", "descricao": "O pipe currency formata 1234.5 como 'R$ 1.234,50' (locale pt-BR ativo)." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/app.component.spec.ts", "cenario": "Dado TestBed com AppComponent, quando cria o componente, então ele existe e renderiza um <router-outlet>." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "frontend/src/app/core/locale.spec.ts", "cenario": "Dado CurrencyPipe com LOCALE_ID pt-BR, quando transform(1234.5, 'BRL'), então retorna 'R$ 1.234,50' (normalizando espaço não separável)." }
    ]
  },
  {
    "id": "B07",
    "etapa": "1-base",
    "titulo": "Login e cadastro com Supabase Auth",
    "acao": "Criar AuthService com supabase-js que expõe session e user como signals, métodos signIn, signUp e signOut; criar LoginComponent com formulário reativo (e-mail, senha) e mensagens de erro.",
    "story": "Como Pedro, quero entrar com e-mail e senha para acessar meus dados em qualquer dispositivo.",
    "arquivos": ["frontend/src/app/core/auth/supabase.client.ts", "frontend/src/app/core/auth/auth.service.ts", "frontend/src/app/features/auth/login/login.component.ts", "frontend/src/app/features/auth/login/login.component.html", "frontend/src/app/features/auth/signup/signup.component.ts"],
    "dependencias": ["B06"],
    "conceito_angular": "Serviços com injeção de dependência (inject()) e signals: o AuthService é um singleton que guarda o estado do login e qualquer componente reage quando ele muda. Reactive Forms validam os campos.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Botão Entrar fica desabilitado enquanto e-mail for inválido ou senha tiver menos de 6 caracteres." },
      { "id": "CA2", "descricao": "Login com sucesso navega para /hoje; erro do Supabase aparece como mensagem na tela." },
      { "id": "CA3", "descricao": "Sessão persiste ao recarregar a página; signOut limpa a sessão e volta para /login." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/features/auth/login/login.component.spec.ts", "cenario": "Dado e-mail 'abc', quando renderiza, então botão Entrar está disabled; com e-mail válido e senha de 6+, fica enabled." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/auth/login/login.component.spec.ts", "cenario": "Dado AuthService mockado resolvendo sucesso, quando submit, então Router.navigate(['/hoje']); rejeitando 'Invalid login', então a mensagem aparece no DOM." },
      { "id": "T3", "criterio": "CA3", "tipo": "unitario", "arquivo": "frontend/src/app/core/auth/auth.service.spec.ts", "cenario": "Dado client supabase mockado com sessão salva, quando o serviço inicia, então session() não é nulo; após signOut, session() é nulo e navega para /login." }
    ]
  },
  {
    "id": "B08",
    "etapa": "1-base",
    "titulo": "Guard de rotas e interceptor com token",
    "acao": "Criar authGuard funcional que redireciona para /login sem sessão, e authInterceptor funcional que adiciona Authorization: Bearer <access_token> nas chamadas para environment.apiUrl e faz signOut em 401.",
    "story": "Como Pedro, quero que as telas privadas só abram logado e que a API receba meu token automaticamente.",
    "arquivos": ["frontend/src/app/core/auth/auth.guard.ts", "frontend/src/app/core/auth/auth.interceptor.ts", "frontend/src/app/app.config.ts", "frontend/src/app/app.routes.ts"],
    "dependencias": ["B07", "B04"],
    "conceito_angular": "Guards (CanActivateFn) decidem se uma rota abre; interceptors (HttpInterceptorFn) alteram toda requisição do HttpClient num único ponto.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Sem sessão, acessar /hoje redireciona para /login." },
      { "id": "CA2", "descricao": "Chamadas para apiUrl levam o header Bearer; chamadas para outros domínios não." },
      { "id": "CA3", "descricao": "Resposta 401 da API faz logout e leva para /login." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "frontend/src/app/core/auth/auth.guard.spec.ts", "cenario": "Dado AuthService com session null, quando o guard roda, então retorna UrlTree para /login." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "frontend/src/app/core/auth/auth.interceptor.spec.ts", "cenario": "Dado HttpTestingController, quando GET apiUrl+'/me' e GET https://outro.com, então só a primeira tem Authorization." },
      { "id": "T3", "criterio": "CA3", "tipo": "unitario", "arquivo": "frontend/src/app/core/auth/auth.interceptor.spec.ts", "cenario": "Dado resposta 401, então AuthService.signOut foi chamado uma vez." }
    ]
  },
  {
    "id": "B09",
    "etapa": "1-base",
    "titulo": "Layout e navegação",
    "acao": "Criar ShellComponent com toolbar, menu lateral (Hoje, Compromissos, Estudos, Finanças, Configurações) responsivo e botão Sair; rotas filhas com lazy loading (loadComponent) e páginas placeholder para cada seção.",
    "story": "Como Pedro, quero navegar entre as áreas do app pelo celular e pelo computador.",
    "arquivos": ["frontend/src/app/layout/shell/shell.component.ts", "frontend/src/app/layout/shell/shell.component.html", "frontend/src/app/app.routes.ts", "frontend/src/app/features/today/today.page.ts", "frontend/src/app/features/commitments/commitments.page.ts", "frontend/src/app/features/studies/studies.page.ts", "frontend/src/app/features/finance/finance.page.ts", "frontend/src/app/features/settings/settings.page.ts"],
    "dependencias": ["B08"],
    "conceito_angular": "Roteamento com rotas filhas e lazy loading: cada seção é carregada só quando acessada; routerLink e routerLinkActive destacam o item atual.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Os 5 itens do menu navegam para suas rotas e o item ativo fica destacado." },
      { "id": "CA2", "descricao": "Em largura < 768px o menu vira gaveta aberta por botão." },
      { "id": "CA3", "descricao": "A rota raiz / redireciona para /hoje." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "e2e", "arquivo": "frontend/e2e/navigation.spec.ts", "cenario": "Dado usuário logado (sessão mockada), quando clica em cada item, então a URL muda e o item tem a classe ativa." },
      { "id": "T2", "criterio": "CA2", "tipo": "e2e", "arquivo": "frontend/e2e/navigation.spec.ts", "cenario": "Dado viewport 375x800, então o menu está oculto e aparece ao clicar no botão de menu." },
      { "id": "T3", "criterio": "CA3", "tipo": "unitario", "arquivo": "frontend/src/app/app.routes.spec.ts", "cenario": "Dado o RouterTestingHarness, quando navega para '/', então a URL final é '/hoje'." }
    ]
  },
  {
    "id": "B10",
    "etapa": "1-base",
    "titulo": "CI no GitHub Actions",
    "acao": "Criar workflow que em push e PR roda `./mvnw verify` no backend e `npm ci && npm test -- --watch=false && npm run build` no frontend, com cache de Maven e npm, disparando só quando a pasta correspondente muda.",
    "story": "Como Pedro, quero que cada PR seja testado automaticamente antes do merge.",
    "arquivos": [".github/workflows/backend.yml", ".github/workflows/frontend.yml"],
    "dependencias": ["B02", "B06"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Um PR que altera backend/ roda o job do backend e ele fica verde." },
      { "id": "CA2", "descricao": "Um PR que altera frontend/ roda o job do frontend e ele fica verde." },
      { "id": "CA3", "descricao": "Um teste quebrado deixa o check vermelho." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": ".github/workflows/backend.yml", "cenario": "Dado um PR de teste mudando backend/, então o check 'backend' termina com success." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": ".github/workflows/frontend.yml", "cenario": "Dado um PR de teste mudando frontend/, então o check 'frontend' termina com success." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": ".github/workflows/backend.yml", "cenario": "Dado um commit temporário com assertEquals(1, 2), então o check falha (reverter em seguida)." }
    ]
  },
  {
    "id": "B11",
    "etapa": "1-base",
    "titulo": "Deploy: Render, Vercel e Supabase",
    "acao": "Criar Dockerfile multi-stage do backend (usuário não root, sem .env na imagem via .dockerignore) e render.yaml (variáveis DB_*, SUPABASE_JWKS_URI, FRONTEND_ORIGIN, porta via $PORT; segredos declarados com sync: false, com valor só no painel do Render); criar vercel.json com rewrite de SPA e build de produção com environment.ts de produção; no Render usar a URL do session pooler do Supabase (porta 5432), porque a conexão direta é só IPv6 e o modo transaction (6543) quebra os prepared statements do JDBC e o lock do Flyway; limitar o pool do Hikari (maximum-pool-size 5) e incluir SUPABASE_ISSUER nas variáveis.",
    "story": "Como Pedro, quero o app publicado para usar no celular e mostrar no portfólio.",
    "arquivos": ["backend/Dockerfile", "backend/.dockerignore", "render.yaml", "frontend/vercel.json", "frontend/src/environments/environment.ts", "frontend/playwright.prod.config.ts"],
    "dependencias": ["B09", "B10"],
    "status": "bloqueada",
    "nota": "Arquivos de deploy e CA1 prontos. CA2 e CA3 dependem do deploy real com as contas do Pedro (Render, Vercel e Supabase); os testes estão prontos em frontend/e2e/smoke-prod.spec.ts (npm run e2e:prod). Substituída pela etapa 9 (verificado em 2026-12-06: o domínio do projeto no Supabase não resolve mais e a API no Render não responde); a V08 e a V09 não dependem mais dela.",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "`docker build` do backend gera imagem que sobe e responde /api/health." },
      { "id": "CA2", "descricao": "Recarregar a página em /financas na Vercel não dá 404 (rewrite SPA)." },
      { "id": "CA3", "descricao": "Login em produção funciona e GET /api/me responde 200 pela URL do Render." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "scripts/smoke-docker.sh", "cenario": "Dado docker build e docker run com envs de teste, quando curl /api/health, então 200." },
      { "id": "T2", "criterio": "CA2", "tipo": "e2e", "arquivo": "frontend/e2e/smoke-prod.spec.ts", "cenario": "Dado BASE_URL da Vercel, quando page.goto('/financas') direto, então a página carrega o app (não 404)." },
      { "id": "T3", "criterio": "CA3", "tipo": "e2e", "arquivo": "frontend/e2e/smoke-prod.spec.ts", "cenario": "Dado usuário de teste, quando faz login em produção, então chega em /hoje e a chamada /api/me retorna 200." }
    ]
  },
  {
    "id": "B12",
    "etapa": "1-base",
    "titulo": "README completo",
    "acao": "Escrever README com visão do produto, arquitetura (diagrama simples), como rodar local (Docker, .env), como rodar testes, deploy, e o fluxo de specs.",
    "story": "Como Pedro, quero um README de portfólio que explique o projeto e deixe qualquer pessoa rodá-lo.",
    "arquivos": ["README.md", "docs/arquitetura.md"],
    "dependencias": ["B11"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Seguindo só o README, em máquina nova, backend e frontend sobem localmente." },
      { "id": "CA2", "descricao": "O README lista todas as variáveis de ambiente usadas no código." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "e2e", "arquivo": "README.md", "cenario": "Dado um clone novo, quando executo os comandos da seção 'Rodando localmente' em ordem, então /api/health e http://localhost:4200 respondem." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "scripts/check-env-docs.sh", "cenario": "Dado os nomes ${VAR} em application*.yml e environment*.ts, então cada um aparece no README e em .env.example." }
    ]
  },
  {
    "id": "B14",
    "etapa": "1-base",
    "titulo": "Apagar os dados de uma seção",
    "acao": "DELETE /api/data/{section} (commitments, tasks, studies ou finance) apaga numa transação tudo o que o usuário tem na seção; seção desconhecida é 404. As tabelas filhas com 'on delete cascade' saem junto; em Finanças a ordem respeita as FKs 'restrict' (lançamentos, agendados, orçamentos, metas, faturas, cartões, contas, categorias, tags) e finance_setup sai para as categorias padrão voltarem no próximo acesso. Preferências, notificações e a conexão com o Google ficam; eventos já publicados no Google Calendar não são apagados. Configurações ganha o bloco 'Apagar dados' com um botão por seção; o diálogo de confirmação ganha typeToConfirm e só libera 'Apagar' depois de digitar APAGAR. Apagar tarefas também cancela os cronômetros salvos no aparelho.",
    "story": "Como Pedro, quero zerar uma seção do app (ex.: as finanças de teste) sem mexer nas outras.",
    "arquivos": [
      "backend/src/main/java/com/porganization/settings/DataResetController.java",
      "backend/src/main/java/com/porganization/settings/DataResetService.java",
      "frontend/src/app/features/settings/data-reset.component.ts",
      "frontend/src/app/features/settings/settings.page.ts",
      "frontend/src/app/shared/confirm-dialog/confirm.dialog.ts"
    ],
    "dependencias": [
      "B04",
      "C01",
      "T01",
      "E01",
      "F01"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "DELETE /api/data/{section} apaga só a seção pedida e só do usuário logado (204); seção desconhecida responde 404 e sem login 401."
      },
      {
        "id": "CA2",
        "descricao": "Apagar finanças funciona com cartão, fatura, compra parcelada, tag e assinatura no cartão; depois as contas vêm vazias e as categorias padrão são criadas de novo."
      },
      {
        "id": "CA3",
        "descricao": "Configurações mostra 'Apagar dados' com Compromissos, Tarefas, Estudos e Finanças; o botão do diálogo só libera com APAGAR digitado; cancelar não chama a API; apagar tarefas limpa os cronômetros."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/settings/DataResetIT.java",
        "cenario": "Compromisso, tarefa e matéria do usuário e de outro; apagar cada seção zera só ela e os dados do outro ficam."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/settings/DataResetIT.java",
        "cenario": "Conta, cartão, compra em 3x, gasto com tag e Netflix no cartão → DELETE finance → tabelas vazias, conta do outro fica, GET categories volta com as padrão."
      },
      {
        "id": "T3",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/settings/DataResetIT.java",
        "cenario": "DELETE /api/data/tudo → 404; sem JWT → 401."
      },
      {
        "id": "T4",
        "criterio": "CA3",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/settings/data-reset.component.spec.ts",
        "cenario": "Quatro botões; 'apagar' não libera, 'APAGAR' libera; DELETE /data/tasks limpa os cronômetros; Cancelar não chama a API."
      },
      {
        "id": "T5",
        "criterio": "CA3",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/settings-data-reset.spec.ts",
        "cenario": "Configurações → Apagar finanças → digita APAGAR → DELETE /api/data/finance e aviso 'Finanças: dados apagados.'"
      }
    ]
  },
  {
    "id": "B15",
    "etapa": "1-base",
    "titulo": "Botão Apagar dados no título de cada seção",
    "acao": "O botão da B14 ficava só no fim de Configurações. Compromissos, Tarefas, Estudos e Finanças trocam o h1 por app-section-title, que mostra o título e o botão 'Apagar dados' ao lado (mesmo diálogo com APAGAR). Depois de apagar, a tela é aberta de novo para todas as partes buscarem os dados. A lógica sai do componente de Configurações para o DataResetService, usado pelos dois.",
    "story": "Como Pedro, quero apagar os dados de uma seção direto nela, sem procurar em Configurações.",
    "arquivos": [
      "frontend/src/app/features/settings/data-reset.service.ts",
      "frontend/src/app/features/settings/section-title.component.ts",
      "frontend/src/app/features/settings/data-reset.component.ts",
      "frontend/src/app/features/commitments/commitments.page.html",
      "frontend/src/app/features/tasks/tasks.page.ts",
      "frontend/src/app/features/studies/studies.page.ts",
      "frontend/src/app/features/finance/finance.page.ts"
    ],
    "dependencias": [
      "B14"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "As quatro seções mostram 'Apagar dados' ao lado do título; confirmar com APAGAR chama DELETE /api/data/{secao}, mostra o aviso e recarrega a tela; cancelar não recarrega."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/settings/section-title.component.spec.ts",
        "cenario": "Título e botão; apagou → navega de novo; cancelou → não navega."
      },
      {
        "id": "T2",
        "criterio": "CA1",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/settings-data-reset.spec.ts",
        "cenario": "Botão visível nas quatro seções; em Finanças, APAGAR → DELETE /api/data/finance e continua em /financas."
      }
    ]
  },
  {
    "id": "B16",
    "etapa": "1-base",
    "titulo": "Atualizar o app quando sai versão nova",
    "acao": "O service worker (das notificações) guarda o app no aparelho e a versão nova só entrava na segunda abertura, sem aviso: depois de um deploy, as telas novas não apareciam. AppUpdateService (carregado à parte, fora do pacote inicial) procura versão nova ao abrir, ao voltar para a aba e a cada 15 minutos (SwUpdate.checkForUpdate); quando a versão termina de baixar (VERSION_READY), recarrega sozinho se a aba está em segundo plano, ou mostra 'Nova versão do app disponível.' com o botão 'Atualizar'. Estado irrecuperável do service worker recarrega a página. Sem service worker (desenvolvimento) não faz nada.",
    "story": "Como Pedro, quero ver as novidades do app assim que são publicadas, sem precisar fechar tudo e abrir de novo.",
    "arquivos": [
      "frontend/src/app/core/update/app-update.service.ts",
      "frontend/src/app/app.config.ts"
    ],
    "dependencias": [
      "I03"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Procura versão nova ao abrir, ao voltar para a aba e a cada 15 minutos."
      },
      {
        "id": "CA2",
        "descricao": "Versão pronta com o app em uso mostra o aviso e só recarrega no 'Atualizar'; com a aba em segundo plano, recarrega sozinho."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "unitario",
        "arquivo": "frontend/src/app/core/update/app-update.service.spec.ts",
        "cenario": "checkForUpdate na abertura, no visibilitychange e depois de 15 min; sem service worker, nada."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "unitario",
        "arquivo": "frontend/src/app/core/update/app-update.service.spec.ts",
        "cenario": "VERSION_READY com a aba visível → aviso e recarrega só no Atualizar; com a aba oculta → recarrega sozinho."
      }
    ]
  }
]
```

### Etapa 2: Compromissos

```json
[
  {
    "id": "C01",
    "etapa": "2-compromissos",
    "titulo": "Modelo de compromissos",
    "acao": "Criar migração V2 com tabela commitments (id uuid, user_id, title, date, start_time null, end_time null, all_day, description, location, done, recurrence_rule jsonb null, created_at, updated_at) com índice (user_id, date); entidade JPA e repositório com consultas sempre filtradas por user_id.",
    "story": "Como Pedro, quero guardar meus compromissos com o mínimo de dados obrigatórios.",
    "arquivos": ["backend/src/main/resources/db/migration/V2__commitments.sql", "backend/src/main/java/com/porganization/commitments/Commitment.java", "backend/src/main/java/com/porganization/commitments/CommitmentRepository.java"],
    "dependencias": ["B05"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Só title, date e user_id são obrigatórios; o resto é opcional." },
      { "id": "CA2", "descricao": "O repositório não retorna compromissos de outro usuário." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/CommitmentRepositoryTest.java", "cenario": "Dado um Commitment só com title, date e user_id, quando save, então persiste; sem title, então falha por constraint." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/CommitmentRepositoryTest.java", "cenario": "Dado compromissos do usuário A e B, quando findByUserIdAndDateBetween(A, ...), então só vêm os de A." }
    ]
  },
  {
    "id": "C02",
    "etapa": "2-compromissos",
    "titulo": "API de criação rápida e CRUD de compromissos",
    "acao": "Criar CommitmentController/Service com POST /api/commitments (DTO com title, date, startTime obrigatórios para criação rápida, resto opcional), GET /api/commitments/{id}, PUT, DELETE, todos escopados ao usuário atual.",
    "story": "Como Pedro, quero criar um compromisso em segundos só com título, dia e hora.",
    "arquivos": ["backend/src/main/java/com/porganization/commitments/CommitmentController.java", "backend/src/main/java/com/porganization/commitments/CommitmentService.java", "backend/src/main/java/com/porganization/commitments/dto/CommitmentRequest.java", "backend/src/main/java/com/porganization/commitments/dto/CommitmentResponse.java"],
    "dependencias": ["C01"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "POST com title, date e startTime responde 201 com Location e o compromisso criado." },
      { "id": "CA2", "descricao": "POST sem title responde 400 apontando o campo." },
      { "id": "CA3", "descricao": "GET/PUT/DELETE de compromisso de outro usuário responde 404." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/CommitmentControllerIT.java", "cenario": "Dado jwt do usuário A, quando POST {title:'Dentista', date:'2026-10-02', startTime:'14:00'}, então 201 e GET do Location retorna o mesmo título." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/CommitmentControllerIT.java", "cenario": "Dado POST sem title, então 400 e errors[0].field == 'title'." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/CommitmentControllerIT.java", "cenario": "Dado compromisso de A, quando B faz GET, PUT e DELETE nele, então 404 nos três e o registro continua intacto." }
    ]
  },
  {
    "id": "C03",
    "etapa": "2-compromissos",
    "titulo": "Consulta por intervalo",
    "acao": "Criar GET /api/commitments?from=YYYY-MM-DD&to=YYYY-MM-DD que devolve os compromissos do intervalo ordenados por data e hora (sem hora primeiro, como 'dia todo'); limitar o intervalo a 400 dias.",
    "story": "Como Pedro, quero ver meus compromissos de um dia, semana, mês ou ano.",
    "arquivos": ["backend/src/main/java/com/porganization/commitments/CommitmentController.java", "backend/src/main/java/com/porganization/commitments/CommitmentService.java"],
    "dependencias": ["C02"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Retorna só itens com from <= date <= to, ordenados por date, depois all_day primeiro, depois start_time." },
      { "id": "CA2", "descricao": "Intervalo com to < from ou maior que 400 dias responde 400." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/CommitmentRangeIT.java", "cenario": "Dado itens em 01/10 10:00, 01/10 dia todo, 02/10 08:00 e 10/10, quando from=01/10&to=02/10, então vem [dia todo, 10:00, 08:00 de 02/10]." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/CommitmentRangeIT.java", "cenario": "Dado from=2026-10-10&to=2026-10-01, então 400; dado intervalo de 401 dias, então 400." }
    ]
  },
  {
    "id": "C04",
    "etapa": "2-compromissos",
    "titulo": "Regra de recorrência e expansão",
    "acao": "Criar RecurrenceRule (freq DAILY|WEEKLY|MONTHLY|YEARLY, interval, byWeekDays, until ou count) e RecurrenceExpander puro que gera as datas de ocorrência dentro de [from, to]; a consulta por intervalo passa a devolver ocorrências (id da série + occurrenceDate).",
    "story": "Como Pedro, quero cadastrar uma vez algo que se repete (aula toda terça, academia seg/qua/sex) e vê-lo em todos os dias certos.",
    "arquivos": ["backend/src/main/java/com/porganization/commitments/recurrence/RecurrenceRule.java", "backend/src/main/java/com/porganization/commitments/recurrence/RecurrenceExpander.java", "backend/src/main/java/com/porganization/commitments/CommitmentService.java", "backend/src/main/java/com/porganization/commitments/dto/OccurrenceResponse.java"],
    "dependencias": ["C03"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "WEEKLY com byWeekDays [MON,WED,FRI] a partir de 2026-10-01 gera 05, 07 e 09/10 na semana seguinte." },
      { "id": "CA2", "descricao": "MONTHLY no dia 31 cai no último dia dos meses menores (30/11, 28/02)." },
      { "id": "CA3", "descricao": "until e count encerram a série; sem nenhum dos dois ela é infinita, mas só o intervalo pedido é expandido." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/commitments/recurrence/RecurrenceExpanderTest.java", "cenario": "Dado a regra semanal, quando expand(2026-10-05, 2026-10-11), então [05, 07, 09]." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/commitments/recurrence/RecurrenceExpanderTest.java", "cenario": "Dado início em 2026-10-31 mensal, quando expand até 2027-02-28, então [31/10, 30/11, 31/12, 31/01, 28/02]." },
      { "id": "T3", "criterio": "CA3", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/commitments/recurrence/RecurrenceExpanderTest.java", "cenario": "Dado DAILY count=3, então 3 datas mesmo com intervalo de 10 dias; dado DAILY sem fim e intervalo de 7 dias, então 7 datas." }
    ]
  },
  {
    "id": "C05",
    "etapa": "2-compromissos",
    "titulo": "Concluir e editar ocorrências",
    "acao": "Criar tabela commitment_exceptions (commitment_id, occurrence_date, done, cancelled, override_title, override_time) e endpoints PATCH /api/commitments/{id}/occurrences/{date} (done, cancelar, alterar só esta) e PATCH /api/commitments/{id}/done para não recorrentes.",
    "story": "Como Pedro, quero marcar como feito um compromisso (ou só a ocorrência de hoje de um recorrente) e ajustar uma ocorrência sem mexer na série.",
    "arquivos": ["backend/src/main/resources/db/migration/V3__commitment_exceptions.sql", "backend/src/main/java/com/porganization/commitments/CommitmentException.java", "backend/src/main/java/com/porganization/commitments/CommitmentService.java", "backend/src/main/java/com/porganization/commitments/CommitmentController.java"],
    "dependencias": ["C04"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Marcar done numa ocorrência afeta só aquela data." },
      { "id": "CA2", "descricao": "Cancelar uma ocorrência a remove da consulta por intervalo." },
      { "id": "CA3", "descricao": "Alterar horário de uma ocorrência muda só aquela data na consulta." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/OccurrenceIT.java", "cenario": "Dado série diária, quando PATCH done=true em 03/10, então a consulta de 02 a 04/10 mostra done só em 03/10." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/OccurrenceIT.java", "cenario": "Dado cancelamento em 03/10, então a consulta de 02 a 04/10 tem 2 ocorrências." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/OccurrenceIT.java", "cenario": "Dado override_time 18:00 em 03/10 numa série às 08:00, então 03/10 vem 18:00 e 04/10 vem 08:00." }
    ]
  },
  {
    "id": "C06",
    "etapa": "2-compromissos",
    "titulo": "Serviço Angular e criação rápida",
    "acao": "Criar CommitmentsService (HttpClient, tipos TypeScript dos DTOs) e QuickAddComponent com uma linha: título, data (padrão hoje) e hora, Enter salva e limpa o campo; exibir snackbar de sucesso ou erro.",
    "story": "Como Pedro, quero digitar título, dia e hora e salvar com Enter, sem abrir formulário grande.",
    "arquivos": ["frontend/src/app/features/commitments/data/commitments.service.ts", "frontend/src/app/features/commitments/data/commitment.model.ts", "frontend/src/app/features/commitments/quick-add/quick-add.component.ts", "frontend/src/app/features/commitments/quick-add/quick-add.component.html"],
    "dependencias": ["C02", "B09"],
    "conceito_angular": "HttpClient devolve Observables (RxJS): a requisição só acontece quando alguém faz subscribe. output() emite um evento do componente filho para o pai avisar que algo foi criado.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Com título preenchido, Enter chama POST com title, date e startTime e limpa o título." },
      { "id": "CA2", "descricao": "Título vazio não envia nada e mostra erro no campo." },
      { "id": "CA3", "descricao": "Após salvar, o componente emite (created) com o compromisso criado." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/quick-add/quick-add.component.spec.ts", "cenario": "Dado HttpTestingController, quando digita 'Dentista', hora 14:00 e Enter, então há um POST com o body esperado e o input fica vazio após a resposta." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/quick-add/quick-add.component.spec.ts", "cenario": "Dado título vazio, quando Enter, então expectNone(POST) e mat-error visível." },
      { "id": "T3", "criterio": "CA3", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/quick-add/quick-add.component.spec.ts", "cenario": "Dado resposta 201, então o spy de created recebeu o objeto retornado." }
    ]
  },
  {
    "id": "C07",
    "etapa": "2-compromissos",
    "titulo": "Visões Hoje e Semana",
    "acao": "Criar CommitmentsPage com abas Hoje/Semana/Mês/Ano (Mês e Ano ficam na C08); implementar Hoje (lista cronológica com checkbox de concluído) e Semana (7 colunas seg a dom com navegação anterior/próxima).",
    "story": "Como Pedro, quero ver o que tenho hoje e na semana e marcar o que já fiz.",
    "arquivos": ["frontend/src/app/features/commitments/commitments.page.ts", "frontend/src/app/features/commitments/views/day-view.component.ts", "frontend/src/app/features/commitments/views/week-view.component.ts", "frontend/src/app/features/commitments/data/date-range.util.ts"],
    "dependencias": ["C05", "C06"],
    "conceito_angular": "input() recebe dados do componente pai; computed() deriva valores de signals (ex.: agrupar ocorrências por dia) e recalcula sozinho quando a lista muda. @for e @if são o controle de fluxo nos templates.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Hoje lista só as ocorrências do dia, com os sem hora no topo." },
      { "id": "CA2", "descricao": "Marcar o checkbox chama o PATCH certo (série ou ocorrência) e risca o item." },
      { "id": "CA3", "descricao": "Semana começa na segunda e 'próxima' carrega a semana seguinte." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/views/day-view.component.spec.ts", "cenario": "Dado input com 3 ocorrências (uma dia todo), então a primeira linha é a de dia todo." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/views/day-view.component.spec.ts", "cenario": "Dado ocorrência recorrente de 03/10, quando clica no checkbox, então PATCH /occurrences/2026-10-03 com done=true e o item recebe a classe 'done'." },
      { "id": "T3", "criterio": "CA3", "tipo": "unitario", "arquivo": "frontend/src/app/features/commitments/data/date-range.util.spec.ts", "cenario": "Dado quinta 2026-10-01, então weekRange retorna 2026-09-28 a 2026-10-04; nextWeek retorna 2026-10-05 a 2026-10-11." }
    ]
  },
  {
    "id": "C08",
    "etapa": "2-compromissos",
    "titulo": "Visões Mês e Ano",
    "acao": "Implementar MonthView (grade 6x7 com contagem e até 3 títulos por dia, clique abre o dia) e YearView (12 mini-meses com marcação de dias com compromisso); ambos consultam o intervalo inteiro numa chamada.",
    "story": "Como Pedro, quero enxergar o mês e o ano para planejar com antecedência.",
    "arquivos": ["frontend/src/app/features/commitments/views/month-view.component.ts", "frontend/src/app/features/commitments/views/year-view.component.ts", "frontend/src/app/features/commitments/data/date-range.util.ts"],
    "dependencias": ["C07"],
    "conceito_angular": "Componentes de apresentação reutilizáveis: o mesmo mini-mês é usado 12 vezes no ano, recebendo o mês por input().",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "A grade do mês de outubro/2026 começa em 28/09 e tem 42 células." },
      { "id": "CA2", "descricao": "Dia com mais de 3 compromissos mostra 3 títulos e '+N'." },
      { "id": "CA3", "descricao": "A visão Ano faz uma única requisição de 01/01 a 31/12." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "frontend/src/app/features/commitments/data/date-range.util.spec.ts", "cenario": "Dado monthGrid(2026, 10), então length 42 e primeiro dia 2026-09-28." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/views/month-view.component.spec.ts", "cenario": "Dado 5 ocorrências no dia 15, então a célula mostra 3 títulos e o texto '+2'." },
      { "id": "T3", "criterio": "CA3", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/views/year-view.component.spec.ts", "cenario": "Dado ano 2026, então HttpTestingController recebe exatamente um GET com from=2026-01-01&to=2026-12-31." }
    ]
  },
  {
    "id": "C09",
    "etapa": "2-compromissos",
    "titulo": "Formulário completo e recorrência na tela",
    "acao": "Criar CommitmentFormDialog (MatDialog) para editar todos os campos, incluindo recorrência (frequência, dias da semana, intervalo, fim por data ou quantidade) e, ao editar um recorrente, perguntar 'só esta ocorrência' ou 'toda a série'; excluir com confirmação.",
    "story": "Como Pedro, quero detalhar um compromisso e configurar repetição quando precisar.",
    "arquivos": ["frontend/src/app/features/commitments/form/commitment-form.dialog.ts", "frontend/src/app/features/commitments/form/commitment-form.dialog.html", "frontend/src/app/features/commitments/form/recurrence-editor.component.ts"],
    "dependencias": ["C07"],
    "conceito_angular": "FormGroup aninhado e validação condicional: o subgrupo de recorrência só é obrigatório quando 'repetir' está ligado. MatDialog abre um componente em modal e devolve um resultado ao fechar.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Ligar 'repetir' semanal exige ao menos um dia da semana." },
      { "id": "CA2", "descricao": "O formulário gera o JSON de recurrenceRule esperado pela API." },
      { "id": "CA3", "descricao": "Editar 'só esta' chama PATCH da ocorrência; 'toda a série' chama PUT." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/form/recurrence-editor.component.spec.ts", "cenario": "Dado freq WEEKLY sem dias, então o form é inválido; marcando MON, fica válido." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/form/commitment-form.dialog.spec.ts", "cenario": "Dado semanal seg/qua a cada 1 semana até 2026-12-31, então o body enviado tem recurrenceRule {freq:'WEEKLY', interval:1, byWeekDays:['MON','WED'], until:'2026-12-31'}." },
      { "id": "T3", "criterio": "CA3", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/form/commitment-form.dialog.spec.ts", "cenario": "Dado edição de ocorrência e escolha 'só esta', então PATCH /occurrences/{date}; escolha 'toda a série', então PUT /commitments/{id}." }
    ]
  },
  {
    "id": "C10",
    "etapa": "2-compromissos",
    "titulo": "Tela Hoje: seção de compromissos",
    "acao": "Criar GET /api/today (TodayController agregador, por enquanto só com commitments do dia no fuso do usuário) e a seção 'Compromissos' na TodayPage com quick add e checkbox; a página será estendida nas etapas 3 e 4.",
    "story": "Como Pedro, quero abrir o app e ver na tela Hoje meus compromissos do dia.",
    "arquivos": ["backend/src/main/java/com/porganization/today/TodayController.java", "backend/src/main/java/com/porganization/today/TodayService.java", "backend/src/main/java/com/porganization/today/TodayResponse.java", "frontend/src/app/features/today/today.page.ts", "frontend/src/app/features/today/sections/today-commitments.component.ts"],
    "dependencias": ["C07"],
    "conceito_angular": "Composição de página: a TodayPage só busca os dados e distribui para componentes de seção, cada um com sua responsabilidade.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "GET /api/today retorna as ocorrências de hoje considerando o fuso do usuário (23h30 em São Paulo ainda é o mesmo dia)." },
      { "id": "CA2", "descricao": "Criar pela quick add na tela Hoje adiciona o item na lista sem recarregar a página." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/today/TodayControllerIT.java", "cenario": "Dado Clock fixo em 2026-10-02T02:30Z e timezone America/Sao_Paulo, quando GET /api/today, então date == 2026-10-01 e vêm os compromissos de 01/10." },
      { "id": "T2", "criterio": "CA2", "tipo": "e2e", "arquivo": "frontend/e2e/today-commitments.spec.ts", "cenario": "Dado usuário logado em /hoje, quando cria 'Reunião' 15:00 pela quick add, então 'Reunião' aparece na lista sem reload." }
    ]
  }
]
```

### Etapa 3: Estudos

```json
[
  {
    "id": "E01",
    "etapa": "3-estudos",
    "titulo": "Modelo de matérias e tags",
    "acao": "Criar migração com subjects (id, user_id, name, color, priority_order int, sessions_per_week int, lesson_minutes int padrão 50, archived) , tags (id, user_id, name único por usuário) e subject_tags; entidades e repositórios.",
    "story": "Como Pedro, quero cadastrar matérias como 'Java Advanced' com tags como 'faculdade' ou 'línguas'.",
    "arquivos": ["backend/src/main/resources/db/migration/V4__subjects_tags.sql", "backend/src/main/java/com/porganization/studies/Subject.java", "backend/src/main/java/com/porganization/studies/Tag.java", "backend/src/main/java/com/porganization/studies/SubjectRepository.java", "backend/src/main/java/com/porganization/studies/TagRepository.java"],
    "dependencias": ["B05"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Nome de tag é único por usuário, sem diferenciar maiúsculas." },
      { "id": "CA2", "descricao": "sessions_per_week aceita 0 a 21 e lesson_minutes 5 a 240 (check constraints)." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/TagRepositoryTest.java", "cenario": "Dado tag 'Faculdade' do usuário A, quando salva 'faculdade' para A, então viola unicidade; para B, então salva." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/SubjectRepositoryTest.java", "cenario": "Dado sessions_per_week=22 ou lesson_minutes=3, quando save e flush, então DataIntegrityViolationException." }
    ]
  },
  {
    "id": "E02",
    "etapa": "3-estudos",
    "titulo": "API de matérias, tags e prioridade",
    "acao": "Criar CRUD /api/subjects (com tagIds), CRUD /api/tags, GET /api/subjects?tag=... e PUT /api/subjects/order recebendo a lista ordenada de ids para gravar priority_order.",
    "story": "Como Pedro, quero gerenciar matérias e definir a ordem de prioridade entre elas.",
    "arquivos": ["backend/src/main/java/com/porganization/studies/SubjectController.java", "backend/src/main/java/com/porganization/studies/SubjectService.java", "backend/src/main/java/com/porganization/studies/TagController.java", "backend/src/main/java/com/porganization/studies/dto/SubjectRequest.java"],
    "dependencias": ["E01"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Nova matéria entra no fim da ordem de prioridade." },
      { "id": "CA2", "descricao": "PUT /order grava priority_order 1..N na ordem recebida e rejeita (400) lista com id faltando, repetido ou de outro usuário." },
      { "id": "CA3", "descricao": "GET /api/subjects?tag=línguas filtra pelas matérias com aquela tag." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/SubjectControllerIT.java", "cenario": "Dado 2 matérias, quando cria a terceira, então priority_order == 3." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/SubjectControllerIT.java", "cenario": "Dado [c,a,b], então GET retorna nessa ordem; dado [a,a,b], então 400." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/SubjectControllerIT.java", "cenario": "Dado Inglês com tag línguas e Java com faculdade, quando filtra línguas, então só Inglês." }
    ]
  },
  {
    "id": "E03",
    "etapa": "3-estudos",
    "titulo": "Tela de matérias e prioridades",
    "acao": "Criar SubjectsPage com lista ordenada por prioridade reordenável por arrastar (CDK DragDrop), chips de tags com filtro, campo de sessões por semana editável na linha e diálogo de criar/editar matéria com seletor de tags (criando tag nova no próprio campo).",
    "story": "Como Pedro, quero arrastar as matérias para definir prioridade e ajustar quantas sessões por semana cada uma recebe.",
    "arquivos": ["frontend/src/app/features/studies/subjects/subjects.page.ts", "frontend/src/app/features/studies/subjects/subject-form.dialog.ts", "frontend/src/app/features/studies/data/studies.service.ts", "frontend/src/app/features/studies/data/study.model.ts"],
    "dependencias": ["E02", "B09"],
    "conceito_angular": "Angular CDK DragDrop (cdkDropList/cdkDrag) e atualização otimista: a lista muda na hora e volta ao estado anterior se a API falhar.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Arrastar uma matéria chama PUT /order com a nova ordem." },
      { "id": "CA2", "descricao": "Se o PUT falhar, a lista volta para a ordem anterior e mostra erro." },
      { "id": "CA3", "descricao": "Clicar num chip de tag filtra a lista." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/features/studies/subjects/subjects.page.spec.ts", "cenario": "Dado [A,B,C], quando dispara drop de índice 2 para 0, então PUT /order com [C,A,B]." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/studies/subjects/subjects.page.spec.ts", "cenario": "Dado resposta 500 no PUT, então a lista renderizada volta a [A,B,C] e aparece snackbar de erro." },
      { "id": "T3", "criterio": "CA3", "tipo": "componente", "arquivo": "frontend/src/app/features/studies/subjects/subjects.page.spec.ts", "cenario": "Dado chip 'línguas' clicado, então só Inglês é renderizado." }
    ]
  },
  {
    "id": "E04",
    "etapa": "3-estudos",
    "titulo": "Modelo de aulas e sessões de estudo",
    "acao": "Criar migração com lessons (id, user_id, subject_id, title, notes, studied_at, duration_minutes) e study_sessions (id, user_id, subject_id, lesson_id null, type LESSON|REVIEW, started_at, ended_at, paused_seconds, status RUNNING|PAUSED|FINISHED|ABANDONED).",
    "story": "Como Pedro, quero registrar o que estudei e quanto tempo levei para o app planejar minhas revisões.",
    "arquivos": ["backend/src/main/resources/db/migration/V5__lessons_sessions.sql", "backend/src/main/java/com/porganization/studies/Lesson.java", "backend/src/main/java/com/porganization/studies/StudySession.java", "backend/src/main/java/com/porganization/studies/StudySessionRepository.java"],
    "dependencias": ["E01"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Existe no máximo uma sessão RUNNING ou PAUSED por usuário (índice único parcial)." },
      { "id": "CA2", "descricao": "A duração efetiva é ended_at - started_at - paused_seconds." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/StudySessionRepositoryTest.java", "cenario": "Dado uma sessão RUNNING do usuário A, quando salva outra RUNNING para A, então violação de unicidade." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/studies/StudySessionTest.java", "cenario": "Dado início 10:00, fim 10:55 e 300s pausados, então effectiveMinutes() == 50." }
    ]
  },
  {
    "id": "E05",
    "etapa": "3-estudos",
    "titulo": "Núcleo FSRS",
    "acao": "Implementar em Java puro (pacote studies.fsrs) o algoritmo FSRS (versão atual publicada pelo projeto open-spaced-repetition, com os parâmetros padrão) com estados New/Learning/Review, cálculo de stability, difficulty e próximo intervalo para retenção desejada 0.9; mapear a nota do app: DIFICIL=Hard(2), OK=Good(3), FACIL=Easy(4). Sem 'Again' porque a revisão é uma mini aula.",
    "story": "Como Pedro, quero que as revisões sejam agendadas por um algoritmo de repetição espaçada confiável.",
    "arquivos": ["backend/src/main/java/com/porganization/studies/fsrs/Fsrs.java", "backend/src/main/java/com/porganization/studies/fsrs/FsrsParameters.java", "backend/src/main/java/com/porganization/studies/fsrs/FsrsCard.java", "backend/src/main/java/com/porganization/studies/fsrs/ReviewGrade.java"],
    "dependencias": [],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Os resultados batem com a implementação de referência (py-fsrs ou ts-fsrs) para a mesma sequência de notas e datas." },
      { "id": "CA2", "descricao": "Para o mesmo estado, o intervalo de FACIL > OK > DIFICIL." },
      { "id": "CA3", "descricao": "O intervalo nunca é menor que 1 dia nem maior que o máximo configurado (365 dias por padrão)." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/studies/fsrs/FsrsReferenceTest.java", "cenario": "Dado fixture JSON gerado com a biblioteca de referência (sequência OK, OK, DIFICIL, FACIL em datas fixas), então stability, difficulty e due batem com tolerância de 1e-4." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/studies/fsrs/FsrsTest.java", "cenario": "Dado um card após duas revisões, quando simula as três notas, então interval(FACIL) > interval(OK) > interval(DIFICIL)." },
      { "id": "T3", "criterio": "CA3", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/studies/fsrs/FsrsTest.java", "cenario": "Dado 30 revisões FACIL seguidas, então todos os intervalos estão em [1, 365]." }
    ]
  },
  {
    "id": "E06",
    "etapa": "3-estudos",
    "titulo": "Timer de estudo (API)",
    "acao": "Criar endpoints POST /api/study/sessions (start com subjectId e type), POST /{id}/pause, /{id}/resume, /{id}/finish (para LESSON recebe title e notes da aula e cria o Lesson) e /{id}/abandon; GET /api/study/sessions/active para retomar após recarregar.",
    "story": "Como Pedro, quero iniciar, pausar e concluir um estudo com timer e não perder o tempo se fechar a aba.",
    "arquivos": ["backend/src/main/java/com/porganization/studies/StudySessionController.java", "backend/src/main/java/com/porganization/studies/StudySessionService.java", "backend/src/main/java/com/porganization/studies/dto/FinishLessonRequest.java"],
    "dependencias": ["E04"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Pausar e retomar acumula paused_seconds corretamente." },
      { "id": "CA2", "descricao": "Iniciar com outra sessão ativa responde 409." },
      { "id": "CA3", "descricao": "Finish de LESSON cria Lesson com duration_minutes igual à duração efetiva." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/StudySessionControllerIT.java", "cenario": "Dado Clock controlável, start 10:00, pause 10:20, resume 10:25, finish 10:55, então paused_seconds == 300 e duração 50 min." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/StudySessionControllerIT.java", "cenario": "Dado sessão RUNNING, quando POST start de novo, então 409." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/StudySessionControllerIT.java", "cenario": "Dado finish com title 'Streams', então existe Lesson 'Streams' com duration_minutes 50 ligada à sessão." }
    ]
  },
  {
    "id": "E07",
    "etapa": "3-estudos",
    "titulo": "Agendamento das revisões (mini aula)",
    "acao": "Criar tabela review_items (lesson_id, user_id, fsrs_state, stability, difficulty, reps, due_date, review_minutes, last_grade); ao finalizar uma LESSON criar o review_item com due no dia seguinte e review_minutes = ceil(duração da aula / 2), mínimo 5; ao finalizar uma REVIEW com grade (DIFICIL|OK|FACIL) aplicar FSRS e reagendar.",
    "story": "Como Pedro, quero que cada aula gere revisões em mini aulas com metade do tempo, reagendadas conforme eu avalio a dificuldade.",
    "arquivos": ["backend/src/main/resources/db/migration/V6__review_items.sql", "backend/src/main/java/com/porganization/studies/ReviewItem.java", "backend/src/main/java/com/porganization/studies/ReviewScheduler.java", "backend/src/main/java/com/porganization/studies/StudySessionService.java"],
    "dependencias": ["E05", "E06"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Aula de 50 min gera review_item com review_minutes 25 e due amanhã." },
      { "id": "CA2", "descricao": "Finish de REVIEW sem grade responde 400; com grade, due_date e estado são atualizados pelo FSRS." },
      { "id": "CA3", "descricao": "Aula de 7 min gera revisão de 5 min (mínimo)." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/ReviewSchedulerIT.java", "cenario": "Dado aula finalizada em 2026-10-01 com 50 min, então review_item.due_date == 2026-10-02 e review_minutes == 25." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/ReviewSchedulerIT.java", "cenario": "Dado revisão finalizada com grade OK, então due_date == hoje + Fsrs.next(card, GOOD).interval e reps == 1; sem grade, então 400." },
      { "id": "T3", "criterio": "CA3", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/studies/ReviewSchedulerTest.java", "cenario": "Dado duração 7, então reviewMinutes(7) == 5; dado 51, então 26." }
    ]
  },
  {
    "id": "E08",
    "etapa": "3-estudos",
    "titulo": "Plano de estudo do dia",
    "acao": "Criar DailyStudyPlanner e GET /api/study/today: primeiro as revisões vencidas (due_date <= hoje, mais atrasadas primeiro), depois as matérias por priority_order que ainda não cumpriram sessions_per_week na semana corrente (seg-dom), sugerindo lesson_minutes.",
    "story": "Como Pedro, quero abrir o app e saber o que estudar hoje, com revisões atrasadas em primeiro lugar.",
    "arquivos": ["backend/src/main/java/com/porganization/studies/DailyStudyPlanner.java", "backend/src/main/java/com/porganization/studies/StudyTodayController.java", "backend/src/main/java/com/porganization/studies/dto/StudyTodayResponse.java"],
    "dependencias": ["E07", "E02"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Revisões vencidas vêm antes de qualquer aula nova, ordenadas da mais atrasada para a mais recente." },
      { "id": "CA2", "descricao": "Matéria que já cumpriu as sessões da semana não aparece como aula sugerida." },
      { "id": "CA3", "descricao": "Aulas sugeridas seguem a ordem de prioridade." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/studies/DailyStudyPlannerTest.java", "cenario": "Dado revisões com due 28/09 e 30/09 e hoje 01/10, então itens [rev 28/09, rev 30/09, aulas...]." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/studies/DailyStudyPlannerTest.java", "cenario": "Dado Java com sessions_per_week 2 e 2 LESSON na semana, então Java não está nas aulas sugeridas." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/StudyTodayControllerIT.java", "cenario": "Dado Inglês prioridade 1 e Java 2, sem sessões na semana, então aulas [Inglês, Java]." }
    ]
  },
  {
    "id": "E09",
    "etapa": "3-estudos",
    "titulo": "Tela do estudo do dia com timer",
    "acao": "Criar StudyTodayPage (lista do plano do dia) e StudySessionComponent: clicar numa matéria ou revisão abre o timer (contagem regressiva do tempo sugerido, pausar/retomar/concluir); concluir aula pede título e notas; concluir revisão pede a nota em 3 botões (Difícil, Ok, Fácil); ao recarregar, retoma a sessão ativa.",
    "story": "Como Pedro, quero clicar na matéria, ver o timer correndo e registrar a aula ou avaliar a revisão ao terminar.",
    "arquivos": ["frontend/src/app/features/studies/today/study-today.page.ts", "frontend/src/app/features/studies/session/study-session.component.ts", "frontend/src/app/features/studies/session/timer.ts", "frontend/src/app/features/studies/session/grade-buttons.component.ts"],
    "dependencias": ["E08", "E03"],
    "conceito_angular": "Timer com signals e effect(): um signal guarda o tempo restante, atualizado por um intervalo que é limpo no DestroyRef quando o componente sai da tela.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "O timer decrementa a cada segundo, para quando pausado e avisa (som/notificação visual) ao chegar a zero, sem encerrar sozinho." },
      { "id": "CA2", "descricao": "Revisão só pode ser concluída escolhendo uma das 3 notas, que é enviada no finish." },
      { "id": "CA3", "descricao": "Recarregar a página com sessão ativa reabre o timer com o tempo correto." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/features/studies/session/study-session.component.spec.ts", "cenario": "Dado vi.useFakeTimers() e sessão de 25 min, quando vi.advanceTimersByTime(3000) e fixture.whenStable(), então mostra 24:57; pausa e avança 5000, continua 24:57; ao zerar, classe 'finished' aparece e a sessão continua aberta (sem fakeAsync: o app é zoneless)." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/studies/session/study-session.component.spec.ts", "cenario": "Dado sessão REVIEW, quando clica em 'Fácil', então POST finish com {grade:'FACIL'}; sem clicar, o botão concluir não existe." },
      { "id": "T3", "criterio": "CA3", "tipo": "e2e", "arquivo": "frontend/e2e/study-timer.spec.ts", "cenario": "Dado sessão iniciada há 2 min, quando page.reload(), então o timer mostra aproximadamente o tempo sugerido menos 2 min." }
    ]
  },
  {
    "id": "E10",
    "etapa": "3-estudos",
    "titulo": "Histórico e estatísticas de estudo",
    "acao": "Criar GET /api/study/stats?from&to (minutos por matéria, sessões por semana vs meta, revisões feitas) e a aba 'Histórico' com lista de aulas por matéria e gráfico simples de minutos por semana.",
    "story": "Como Pedro, quero ver quanto estudei de cada matéria e se estou cumprindo a meta semanal.",
    "arquivos": ["backend/src/main/java/com/porganization/studies/StudyStatsService.java", "backend/src/main/java/com/porganization/studies/StudyStatsController.java", "frontend/src/app/features/studies/history/study-history.page.ts"],
    "dependencias": ["E09"],
    "conceito_angular": "Resource/rxResource (ou toSignal) para carregar dados assíncronos direto como signal, com estados de carregando e erro no template.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Minutos por matéria somam só sessões FINISHED no intervalo." },
      { "id": "CA2", "descricao": "A aba mostra, por matéria, 'X de Y sessões nesta semana'." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/studies/StudyStatsIT.java", "cenario": "Dado sessões FINISHED de 50 e 25 min e uma ABANDONED de 30, então total da matéria == 75." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/studies/history/study-history.page.spec.ts", "cenario": "Dado stats com Java 1 de 3, então o texto '1 de 3 sessões' aparece na linha de Java." }
    ]
  },
  {
    "id": "E11",
    "etapa": "3-estudos",
    "titulo": "Tela Hoje: seção de estudos",
    "acao": "Incluir o plano de estudo do dia no GET /api/today e criar a seção 'Estudos' na TodayPage com revisões vencidas destacadas primeiro e botão que abre o timer.",
    "story": "Como Pedro, quero ver na tela Hoje o que estudar, com as revisões atrasadas no topo.",
    "arquivos": ["backend/src/main/java/com/porganization/today/TodayService.java", "backend/src/main/java/com/porganization/today/TodayResponse.java", "frontend/src/app/features/today/sections/today-studies.component.ts"],
    "dependencias": ["E09", "C10"],
    "conceito_angular": "Pipes e computed(): os dias de atraso são derivados da due_date com computed() e o texto '1 dia' / '2 dias' é pluralizado no template com I18nPluralPipe.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "GET /api/today inclui studies.reviews e studies.lessons na ordem do planner." },
      { "id": "CA2", "descricao": "Revisões vencidas aparecem antes das aulas, com selo 'Revisão · X dias de atraso' quando atrasadas." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/today/TodayControllerIT.java", "cenario": "Dado 1 revisão vencida e 1 matéria pendente, então response.studies.reviews tem 1 e lessons tem 1." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/today/sections/today-studies.component.spec.ts", "cenario": "Dado revisão com due há 2 dias, então o primeiro item mostra 'Revisão · 2 dias de atraso'." }
    ]
  },
  {
    "id": "E12",
    "etapa": "3-estudos",
    "titulo": "Agenda de estudos: dia, semana e mês",
    "acao": "GET /api/study/calendar?from&to (até 62 dias) devolve, dia a dia: até hoje as sessões concluídas (matéria, aula ou revisão, minutos); em hoje as revisões atrasadas; de hoje em diante as revisões no dia do vencimento e as aulas que faltam para a meta semanal de cada matéria, espalhadas pelos dias que faltam da semana (StudyCalendarPlanner: por prioridade, no dia menos carregado perto de um espaçamento regular, sem repetir a matéria no dia nem hoje se já teve aula). Nova aba Agenda em Estudos com Dia, Semana e Mês no visual da agenda de compromissos (aula sugerida lavender, revisão steel, atrasada ink, estudado com ✓).",
    "story": "Como Pedro, quero ver o que vou estudar em cada dia da semana e do mês, e o que já estudei, como vejo meus compromissos.",
    "arquivos": [
      "backend/src/main/java/com/porganization/studies/StudyCalendarPlanner.java",
      "backend/src/main/java/com/porganization/studies/StudyCalendarService.java",
      "backend/src/main/java/com/porganization/studies/StudyCalendarController.java",
      "frontend/src/app/features/studies/agenda/study-agenda.page.ts"
    ],
    "dependencias": [
      "E08",
      "E11"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Dias passados mostram as sessões concluídas; revisões vencidas antes de hoje aparecem em hoje como atrasadas; as futuras, no dia do vencimento."
      },
      {
        "id": "CA2",
        "descricao": "As aulas que faltam para a meta da semana aparecem espalhadas de hoje a domingo, sem repetir a matéria no mesmo dia; meta cumprida não gera aula; semanas seguintes recebem a meta inteira."
      },
      {
        "id": "CA3",
        "descricao": "A aba Agenda mostra Dia, Semana e Mês com navegação; clicar num dia do mês abre a visão Dia."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA2",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyCalendarPlannerTest.java",
        "cenario": "Quarta, Java meta 3 com 1 feita e Inglês meta 2 → 2 aulas de cada de qua a dom, sem dia repetido; semana seguinte com meta 3 → ter, qui e sáb."
      },
      {
        "id": "T2",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyCalendarIT.java",
        "cenario": "Duas aulas de Java na segunda; na quinta a semana mostra as duas feitas na segunda, as revisões de 29/09 em hoje como atrasadas e duas aulas de Inglês de quinta a domingo."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/studies/agenda/study-agenda.page.spec.ts",
        "cenario": "Abre na semana com '✓ Java: Streams', 'Revisão: Lambdas' atrasada e 'Aula de Inglês' em hoje; Mês consulta a grade de 42 dias; clicar em hoje abre o Dia."
      }
    ]
  },
  {
    "id": "E13",
    "etapa": "3-estudos",
    "titulo": "Dias de estudo por matéria e arrastar a aula na agenda",
    "acao": "V27: subjects.study_days (null = qualquer dia) e study_lesson_pins (aula fixada num dia). A distribuição automática da agenda só usa os dias de estudo da matéria; aulas fixadas ficam no dia escolhido, contam na meta e o resto se espalha em volta. POST /api/study/calendar/moves {subjectId, from, to} move a aula dentro da mesma semana, de hoje em diante, fixando as outras aulas da matéria onde estão; DELETE /api/study/calendar/pins?subjectId&week volta a semana ao automático. Front: 'Dias de estudo' no formulário da matéria; na Semana arrastar a aula (CDK) para outro dia; no Dia, menu 'Mover para…' e 'Voltar ao automático'.",
    "story": "Como Pedro, quero dizer em que dias posso estudar cada matéria e arrastar a aula para o dia que eu preferir.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V27__study_days_and_pins.sql",
      "backend/src/main/java/com/porganization/studies/StudyCalendarPlanner.java",
      "backend/src/main/java/com/porganization/studies/StudyCalendarService.java",
      "frontend/src/app/features/studies/subjects/subject-form.dialog.ts",
      "frontend/src/app/features/studies/agenda/study-agenda.page.ts"
    ],
    "dependencias": [
      "E12"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Com dias de estudo escolhidos, a agenda só coloca aulas da matéria nesses dias (uma por dia; a meta é limitada pelos dias); lista vazia volta a qualquer dia."
      },
      {
        "id": "CA2",
        "descricao": "Arrastar a aula para outro dia da mesma semana a fixa lá; as outras aulas da matéria ficam onde estavam; a fixada mostra 📌."
      },
      {
        "id": "CA3",
        "descricao": "Mover para o passado ou outra semana é recusado (400); para dia que já tem aula da matéria, 409; 'Voltar ao automático' devolve a distribuição original."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyCalendarPlannerTest.java",
        "cenario": "Java meta 3 só sáb e dom → aulas em 10/10 e 11/10."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyCalendarPlannerTest.java",
        "cenario": "Java meta 2 fixada na sexta → sexta (pinned) e mais uma automática em outro dia."
      },
      {
        "id": "T3",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyCalendarMoveIT.java",
        "cenario": "Inglês com studyDays [FRI, SUN] → aulas em 02/10 e 04/10; studyDays [] volta a qualquer dia."
      },
      {
        "id": "T4",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyCalendarMoveIT.java",
        "cenario": "Mover para um dia livre fixa; passado/outra semana → 400; dia com aula → 409; DELETE pins → distribuição original."
      },
      {
        "id": "T5",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/studies/agenda/study-agenda.page.spec.ts",
        "cenario": "Mover a aula tira de hoje na hora, POST /moves {subjectId, from, to} e recarrega a semana; soltar só de hoje em diante e na mesma semana."
      }
    ]
  },
  {
    "id": "E14",
    "etapa": "3-estudos",
    "titulo": "Matérias com aulas definidas",
    "acao": "Matéria ganha o tipo lesson_mode: FREE (como antes, o título da aula é digitado ao terminar o timer) ou PLANNED (a matéria tem a lista de aulas na ordem do curso). V29 cria planned_lessons (título, position 1..N, lesson_id preenchido quando estudada) com RLS. API /api/subjects/{id}/planned-lessons: GET, POST {titles} inclui no fim ignorando linhas vazias (até 500 por matéria), PATCH /{id} renomeia, DELETE /{id} renumera, PUT /order grava a sequência (lista exata). SubjectResponse traz lessonMode, plannedTotal e plannedDone. Front: 'Tipo' (Livre / Com aulas definidas) no formulário da matéria; na lista, botão 'Aulas 3/12' abre o diálogo com as aulas numeradas, arrastar para reordenar, clicar no nome para renomear, excluir, estudadas marcadas e um campo para colar várias aulas, uma por linha.",
    "story": "Como Pedro, quero cadastrar as aulas de um curso na ordem em que vou estudar, e deixar matérias livres quando não tenho um roteiro.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V29__planned_lessons.sql",
      "backend/src/main/java/com/porganization/studies/PlannedLessonService.java",
      "backend/src/main/java/com/porganization/studies/PlannedLessonController.java",
      "backend/src/main/java/com/porganization/studies/SubjectService.java",
      "frontend/src/app/features/studies/subjects/planned-lessons.dialog.ts",
      "frontend/src/app/features/studies/subjects/subject-form.dialog.html",
      "frontend/src/app/features/studies/subjects/subjects.page.html"
    ],
    "dependencias": [
      "E02",
      "E03"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Criar ou editar matéria com lessonMode PLANNED grava o tipo; a lista de matérias traz lessonMode, plannedTotal e plannedDone e mostra 'Aulas feitas/total' só nas PLANNED."
      },
      {
        "id": "CA2",
        "descricao": "Incluir várias aulas põe no fim na ordem (linhas vazias ignoradas); reordenar exige a lista exata; renomear e excluir funcionam e a sequência fica 1..N sem buracos."
      },
      {
        "id": "CA3",
        "descricao": "Matéria de outro usuário responde 404; lista só com linhas vazias e lessonMode inválido respondem 400."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/PlannedLessonIT.java",
        "cenario": "Java PLANNED com 3 aulas (uma linha vazia) e Inglês FREE → GET /subjects com 3/0 e 0; PUT muda Inglês para PLANNED."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/PlannedLessonIT.java",
        "cenario": "A, B, C → ordem C, A, B; lista incompleta 400; renomeia; exclui e renumera; nova entra na posição 3."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/PlannedLessonIT.java",
        "cenario": "Outro usuário 404 no GET e no POST; titles só com espaço 400; lessonMode OUTRO 400."
      },
      {
        "id": "T4",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/studies/subjects/planned-lessons.dialog.spec.ts",
        "cenario": "Lista com a estudada marcada; colar linhas manda os títulos limpos; arrastar manda a ordem e volta se falhar; excluir renumera."
      },
      {
        "id": "T5",
        "criterio": "CA1",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/studies/subjects/subjects.page.spec.ts",
        "cenario": "Java PLANNED 3/12 mostra 'Aulas 3/12'; Inglês FREE não mostra o botão."
      },
      {
        "id": "T6",
        "criterio": "CA1",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/study-planned-lessons.spec.ts",
        "cenario": "Matérias → Aulas de Java → cola 3 aulas → aparecem em ordem com '0 de 3 estudadas' e o botão vira 'Aulas 0/3'."
      }
    ]
  },
  {
    "id": "E15",
    "etapa": "3-estudos",
    "titulo": "Plano da semana: gerar e ajustar",
    "acao": "V30 cria study_week_plans (user_id, week = segunda-feira) e study_week_slots (matéria e dia, uma por matéria por dia), com RLS. Semana com plano mostra só as aulas do plano (Day.planned = true); sem plano, a previsão automática de antes. POST /api/study/week/generate?week= sorteia: cada matéria, por prioridade, recebe a meta semanal menos as aulas feitas na semana, em dias sorteados entre os dias de estudo dela de hoje até domingo, uma por dia, sempre entre os dias menos carregados (StudyWeekGenerator, lógica pura). POST /api/study/week/slots inclui, DELETE /api/study/week/slots tira, POST /api/study/calendar/moves passa a mover no plano; antes de mexer numa semana automática, a previsão dela vira o plano. DELETE /api/study/week?week= volta ao automático (apaga plano, aulas e fixadas da semana); o DELETE /calendar/pins sai. Nas matérias com aulas definidas (E14), as aulas da agenda, em ordem de data e desde a semana de hoje, recebem as aulas pendentes da lista (title e plannedLessonId). Front, na Semana: selo 'Plano da semana' ou dica da previsão automática, 'Gerar semana' (confirma se já há plano), 'Voltar ao automático', '+ Aula' por dia com menu de matérias, × para tirar; no Dia, o menu da aula ganha 'Tirar deste dia'; a aula mostra 'Java: Laços'. Apagar dados de Estudos inclui study_week_plans.",
    "story": "Como Pedro, quero montar a semana de estudos escolhendo os dias de cada aula, ou gerar uma semana sorteada e só ajustar.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V30__study_week_plans.sql",
      "backend/src/main/java/com/porganization/studies/StudyWeekGenerator.java",
      "backend/src/main/java/com/porganization/studies/StudyWeekPlanService.java",
      "backend/src/main/java/com/porganization/studies/StudyWeekPlanController.java",
      "backend/src/main/java/com/porganization/studies/StudyCalendarPlanner.java",
      "backend/src/main/java/com/porganization/studies/StudyCalendarService.java",
      "frontend/src/app/features/studies/agenda/study-agenda.page.ts"
    ],
    "dependencias": [
      "E13",
      "E14"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Gerar semana respeita meta menos o feito, dias de estudo, de hoje em diante, uma aula por matéria por dia e não amontoa; sorteios diferentes podem dar semanas diferentes; semana passada responde 400."
      },
      {
        "id": "CA2",
        "descricao": "Incluir, tirar e mover numa semana automática guardam a previsão como plano e aplicam a mudança; repetido responde 409, passado 400, matéria de outro usuário 404; voltar ao automático devolve a previsão original."
      },
      {
        "id": "CA3",
        "descricao": "Em matéria com aulas definidas, cada aula da agenda mostra a próxima aula pendente da lista, na ordem das datas; matéria livre fica sem nome."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA2",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyCalendarPlannerTest.java",
        "cenario": "Semana com plano usa só as aulas do plano a partir de hoje e marca planned; aulas recebem Laços e Classes em ordem, e acabam sem nome."
      },
      {
        "id": "T2",
        "criterio": "CA1",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyWeekGeneratorTest.java",
        "cenario": "20 sorteios: Java 2 de hoje em diante, Inglês só sex a dom, Cálculo 5 sem repetir, no máximo 3 por dia; 30 sementes dão mais de uma semana; semana futura usa a meta inteira."
      },
      {
        "id": "T3",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyWeekPlanIT.java",
        "cenario": "POST generate na semana de hoje → 7 dias planned, Java 2 e Inglês 1, GET igual; semana passada 400."
      },
      {
        "id": "T4",
        "criterio": "CA2",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyWeekPlanIT.java",
        "cenario": "Incluir Inglês num dia livre mantém a prevista; repetido 409; passado 400; tirar a prevista; tirar de novo 409; DELETE week volta à previsão."
      },
      {
        "id": "T5",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/StudyWeekPlanIT.java",
        "cenario": "Java com Variáveis, Laços, Classes → as 2 aulas da semana vêm com Variáveis e Laços e plannedLessonId; Inglês sem título."
      },
      {
        "id": "T6",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/studies/agenda/study-agenda.page.spec.ts",
        "cenario": "Previsão automática → Gerar semana chama generate e recarrega com 'Plano da semana'; × chama DELETE slots; Voltar ao automático chama DELETE week; incluir manda matéria e dia."
      },
      {
        "id": "T7",
        "criterio": "CA1",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/study-week-plan.spec.ts",
        "cenario": "Agenda mostra 'Java: Variáveis' hoje; Gerar semana → 'Plano da semana'; tirar a aula de hoje some do dia."
      }
    ]
  },
  {
    "id": "E16",
    "etapa": "3-estudos",
    "titulo": "Estudar a aula do plano",
    "acao": "V31 adiciona study_sessions.planned_lesson_id. Iniciar uma aula (LESSON) em matéria com aulas definidas guarda qual aula da lista é: a escolhida (plannedLessonId, precisa ser da matéria e não estudada: senão 404 ou 409) ou a próxima pendente. A sessão devolve plannedLessonId e plannedLessonTitle; ao terminar sem título vale o nome da aula da lista, e planned_lessons.lesson_id passa a apontar para a aula criada (a lista marca estudada e a próxima vira a sugerida). GET /api/study/today: na semana com plano (E15), as aulas de hoje são as do plano; nas matérias com aulas definidas, cada sugestão traz a próxima aula da lista. Front: 'Java: Laços' em Estudos > Hoje e na tela Hoje, Estudar manda o plannedLessonId, o timer mostra o nome da aula e o título já vem preenchido ao concluir. Também dá 1 s de folga no e2e do timer, que falhava no limite do segundo.",
    "story": "Como Pedro, quero começar a aula do plano já sabendo qual é e sem digitar o nome dela.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V31__session_planned_lesson.sql",
      "backend/src/main/java/com/porganization/studies/StudySessionService.java",
      "backend/src/main/java/com/porganization/studies/StudyTodayService.java",
      "backend/src/main/java/com/porganization/studies/PlannedLessonService.java",
      "frontend/src/app/features/studies/today/study-today.page.ts",
      "frontend/src/app/features/studies/session/study-session.component.ts",
      "frontend/src/app/features/today/sections/today-studies.component.ts"
    ],
    "dependencias": [
      "E09",
      "E14",
      "E15"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Hoje sugere a próxima aula da lista; iniciar sem escolher pega ela; terminar sem título usa o nome dela, marca como estudada (plannedDone sobe) e a próxima passa a ser a sugerida; no front o nome aparece na sugestão, no timer e no título."
      },
      {
        "id": "CA2",
        "descricao": "Escolher outra aula da lista estuda essa; aula já estudada responde 409 e aula que não é da matéria 404."
      },
      {
        "id": "CA3",
        "descricao": "Com plano na semana, Hoje mostra só as aulas do plano de hoje."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/PlannedLessonSessionIT.java",
        "cenario": "Java com 3 aulas: today traz Variáveis; sessão sem escolha pega Variáveis; finish sem título → lista com a 1ª estudada, plannedDone 1, histórico 'Variáveis', today passa a Laços."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/PlannedLessonSessionIT.java",
        "cenario": "Estuda a 3ª; começar a 3ª de novo 409; id inexistente 404."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/PlannedLessonSessionIT.java",
        "cenario": "Plano com só Inglês hoje → today traz só Inglês, sem aula da lista."
      },
      {
        "id": "T4",
        "criterio": "CA1",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/studies/session/study-session.component.spec.ts",
        "cenario": "Sessão com plannedLessonTitle Laços: aparece no timer, o título vem preenchido e vai no finish."
      },
      {
        "id": "T5",
        "criterio": "CA1",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/study-planned-session.spec.ts",
        "cenario": "'Java: Laços' em Estudos > Hoje → Estudar manda plannedLessonId p2 → timer com Laços → Concluir com o título preenchido."
      }
    ]
  },
  {
    "id": "E17",
    "etapa": "3-estudos",
    "titulo": "Pré-requisitos entre matérias",
    "acao": "V32 cria subject_prerequisites (matéria → matérias de que depende, sem depender dela mesma) e subjects.completed_at. Uma matéria está completa quando todas as aulas definidas foram estudadas, ou quando foi marcada como concluída (a livre só termina assim). Fica bloqueada enquanto alguma de que depende, não arquivada, não estiver completa. Concluídas e bloqueadas ficam em espera: fora da previsão automática, do Gerar semana e das sugestões automáticas de Hoje; incluir à mão no plano e estudar continuam valendo (exceção). SubjectRequest ganha prerequisiteIds (lista vazia tira; precisam ser do usuário e não podem fechar ciclo: 400) e completed; SubjectResponse traz prerequisiteIds, completed e blockedBy (nome e progresso). Front: 'Depende de' (seleção múltipla) e 'Matéria concluída' (só na livre) no formulário; na lista, cadeado 'Depois de Física I (45/108)' ou 'Concluída'.",
    "story": "Como Pedro, quero que Física II só entre no meu plano depois que eu terminar Física I, e Matemática depois de Matemática Básica.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V32__subject_prerequisites.sql",
      "backend/src/main/java/com/porganization/studies/SubjectPrerequisiteService.java",
      "backend/src/main/java/com/porganization/studies/SubjectService.java",
      "backend/src/main/java/com/porganization/studies/StudyCalendarPlanner.java",
      "backend/src/main/java/com/porganization/studies/StudyCalendarService.java",
      "backend/src/main/java/com/porganization/studies/StudyTodayService.java",
      "frontend/src/app/features/studies/subjects/subject-form.dialog.html",
      "frontend/src/app/features/studies/subjects/subjects.page.html"
    ],
    "dependencias": [
      "E14",
      "E15",
      "E16"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Matéria que depende de outra incompleta vem com blockedBy (nome e progresso) e fica fora da previsão automática, do Gerar semana e das sugestões de Hoje; incluir à mão no plano funciona."
      },
      {
        "id": "CA2",
        "descricao": "Ao estudar a última aula da matéria de que depende, a dependente é liberada e a terminada vem como completed (sai das sugestões); arquivar a de que depende também libera."
      },
      {
        "id": "CA3",
        "descricao": "Matéria livre é completa quando marcada como concluída e volta a bloquear se desmarcada; a com aulas definidas não é marcada à mão pelo formulário."
      },
      {
        "id": "CA4",
        "descricao": "Depender dela mesma, fechar ciclo ou matéria inexistente responde 400; lista vazia tira as dependências."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/SubjectPrerequisiteIT.java",
        "cenario": "Física II depende de Física I (0/2): blockedBy, fora da semana, de Hoje e do gerado; incluída à mão aparece; estudar as 2 aulas libera e Física I fica completed e sai de Hoje."
      },
      {
        "id": "T2",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/SubjectPrerequisiteIT.java",
        "cenario": "Inglês I livre: completed true libera Inglês II e tira Inglês I da semana; false bloqueia de novo; arquivar libera."
      },
      {
        "id": "T3",
        "criterio": "CA4",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/studies/SubjectPrerequisiteIT.java",
        "cenario": "Matemática Básica dependendo dela mesma, de Física I (ciclo) ou de id inexistente: 400; Física I com lista vazia fica sem dependências."
      },
      {
        "id": "T4",
        "criterio": "CA3",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/studies/subjects/subject-form.dialog.spec.ts",
        "cenario": "'Depende de' lista as outras matérias; PUT com prerequisiteIds e completed; com aulas definidas não mostra 'Matéria concluída' e manda completed false."
      },
      {
        "id": "T5",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/studies/subjects/subjects.page.spec.ts",
        "cenario": "Concluída mostra 'Concluída'; bloqueada mostra 'Depois de Matemática (45/108), Inglês'."
      },
      {
        "id": "T6",
        "criterio": "CA1",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/study-prerequisites.spec.ts",
        "cenario": "Editar Física II, escolher Física I em 'Depende de', salvar → PUT com prerequisiteIds e cadeado 'Depois de Física I (45/108)'."
      }
    ]
  }
]
```

### Etapa 4: Finanças

```json
[
  {
    "id": "F01",
    "etapa": "4-financas",
    "titulo": "Contas",
    "acao": "Criar migração e CRUD /api/finance/accounts (name, type CHECKING|SAVINGS|CASH|INVESTMENT, initial_balance NUMERIC(14,2), archived) e cálculo de saldo atual = saldo inicial + transações efetivadas. Configurar o Jackson para serializar BigDecimal como string com 2 casas (o Jackson 3 do Boot 4 serializa como número por padrão), num único ponto em config/JacksonConfig.",
    "story": "Como Pedro, quero cadastrar minhas contas e ver o saldo de cada uma.",
    "arquivos": ["backend/src/main/resources/db/migration/V7__accounts.sql", "backend/src/main/java/com/porganization/finance/accounts/Account.java", "backend/src/main/java/com/porganization/finance/accounts/AccountController.java", "backend/src/main/java/com/porganization/finance/accounts/AccountService.java", "backend/src/main/java/com/porganization/config/JacksonConfig.java"],
    "dependencias": ["B05"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Valores trafegam como string decimal no JSON e são BigDecimal com escala 2 no Java." },
      { "id": "CA2", "descricao": "Conta com transações não pode ser excluída (409), só arquivada." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/accounts/AccountControllerIT.java", "cenario": "Dado POST initialBalance '1000.10', então GET devolve '1000.10' (não 1000.1 nem float)." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/accounts/AccountControllerIT.java", "cenario": "Dado conta sem transações, quando PATCH archived=true, então 200 e some da lista padrão; DELETE de conta sem uso responde 204. O caso 'conta com 1 transação → DELETE 409' entra neste mesmo arquivo na F03, quando a tabela de transações (FK on delete restrict) passa a existir." }
    ]
  },
  {
    "id": "F02",
    "etapa": "4-financas",
    "titulo": "Categorias e tags financeiras",
    "acao": "Criar categories (name, kind INCOME|EXPENSE, color, icon) com seed de categorias padrão criadas no primeiro acesso do usuário, e finance_tags; CRUD /api/finance/categories e /api/finance/tags.",
    "story": "Como Pedro, quero classificar gastos e rendas por categoria e tags livres.",
    "arquivos": ["backend/src/main/resources/db/migration/V8__categories_tags.sql", "backend/src/main/java/com/porganization/finance/categories/Category.java", "backend/src/main/java/com/porganization/finance/categories/CategoryService.java", "backend/src/main/java/com/porganization/finance/categories/CategoryController.java"],
    "dependencias": ["F01"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "No primeiro GET de categorias o usuário recebe o conjunto padrão (Alimentação, Transporte, Moradia, Lazer, Saúde, Educação, Salário, Outros), uma única vez." },
      { "id": "CA2", "descricao": "Categoria em uso não pode ser excluída (409)." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/categories/CategoryControllerIT.java", "cenario": "Dado usuário novo, quando GET duas vezes, então as duas respostas têm as mesmas 8 categorias e o banco tem 8 linhas." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/categories/CategoryControllerIT.java", "cenario": "Dado categoria sem uso, quando DELETE, então 204. O caso 'transação na categoria Lazer → DELETE 409' entra na F03 (CA5/T5), quando a tabela de transações (FK on delete restrict) passa a existir." }
    ]
  },
  {
    "id": "F03",
    "etapa": "4-financas",
    "titulo": "Transações de renda e gasto",
    "acao": "Criar transactions (account_id, type INCOME|EXPENSE|TRANSFER, amount > 0, date, description, category_id, paid boolean, card_statement_id uuid null sem FK, pois card_statements só nasce na F05, installment info null) com CRUD /api/finance/transactions e listagem filtrável por mês, conta, categoria, tag e tipo.",
    "story": "Como Pedro, quero registrar rendas e gastos e filtrá-los por mês e categoria.",
    "arquivos": ["backend/src/main/resources/db/migration/V9__transactions.sql", "backend/src/main/java/com/porganization/finance/transactions/Transaction.java", "backend/src/main/java/com/porganization/finance/transactions/TransactionController.java", "backend/src/main/java/com/porganization/finance/transactions/TransactionService.java", "backend/src/main/java/com/porganization/finance/transactions/TransactionSpecifications.java"],
    "dependencias": ["F02"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "amount <= 0 responde 400; a categoria precisa ser do mesmo kind do tipo (gasto com categoria de gasto)." },
      { "id": "CA2", "descricao": "Saldo da conta = inicial + rendas pagas - gastos pagos." },
      { "id": "CA3", "descricao": "Filtros combinados (mês + categoria + tag) retornam só o que casa com todos." },
      { "id": "CA4", "descricao": "Conta com transações não pode ser excluída (409), só arquivada (completa o CA2 da F01)." },
      { "id": "CA5", "descricao": "Categoria em uso não pode ser excluída (409) (completa o CA2 da F02)." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/transactions/TransactionControllerIT.java", "cenario": "Dado amount '0.00', então 400; dado EXPENSE com categoria Salário, então 400." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/transactions/TransactionControllerIT.java", "cenario": "Dado inicial 1000.00, renda 2500.00 paga, gasto 300.55 pago e gasto 100.00 não pago, então saldo == 3199.45." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/transactions/TransactionControllerIT.java", "cenario": "Dado 4 transações variando mês, categoria e tag, quando filtra month=2026-10&category=Lazer&tag=viagem, então só 1." },
      { "id": "T4", "criterio": "CA4", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/accounts/AccountControllerIT.java", "cenario": "Dado conta com 1 transação, quando DELETE, então 409 e a conta continua; PATCH archived=true, então 200." },
      { "id": "T5", "criterio": "CA5", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/categories/CategoryControllerIT.java", "cenario": "Dado transação na categoria Lazer, quando DELETE Lazer, então 409 e a categoria continua." }
    ]
  },
  {
    "id": "F04",
    "etapa": "4-financas",
    "titulo": "Transferências entre contas",
    "acao": "Implementar POST /api/finance/transfers criando atomicamente a saída e a entrada ligadas por transfer_group_id; editar ou excluir uma perna afeta as duas.",
    "story": "Como Pedro, quero mover dinheiro entre minhas contas sem contar como renda ou gasto.",
    "arquivos": ["backend/src/main/java/com/porganization/finance/transactions/TransferService.java", "backend/src/main/java/com/porganization/finance/transactions/TransferController.java", "backend/src/main/resources/db/migration/V10__transfer_group.sql"],
    "dependencias": ["F03"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Transferir 200.00 de A para B reduz A em 200.00 e aumenta B em 200.00; o total geral não muda." },
      { "id": "CA2", "descricao": "Transferências não entram nos totais de renda e gasto do mês." },
      { "id": "CA3", "descricao": "Conta de origem igual à de destino responde 400." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/transactions/TransferIT.java", "cenario": "Dado A=500.00 e B=0.00, quando transfere 200.00, então A=300.00, B=200.00 e soma=500.00." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/transactions/TransferIT.java", "cenario": "Dado só uma transferência no mês, então o resumo mensal tem income=0.00 e expense=0.00." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/transactions/TransferIT.java", "cenario": "Dado from == to, então 400." }
    ]
  },
  {
    "id": "F05",
    "etapa": "4-financas",
    "titulo": "Cartão de crédito e fatura correta",
    "acao": "Criar credit_cards (name, limit, closing_day, due_day, payment_account_id) e card_statements (card_id, reference_month, closing_date, due_date, status OPEN|CLOSED|PAID); adicionar na V11 a FK transactions.card_statement_id → card_statements(id); criar StatementResolver que, dada a data da compra, encontra ou cria a fatura certa (compra no dia do fechamento ou depois vai para a próxima).",
    "story": "Como Pedro, quero lançar compras do cartão manualmente e que caiam na fatura certa.",
    "arquivos": ["backend/src/main/resources/db/migration/V11__credit_cards.sql", "backend/src/main/java/com/porganization/finance/cards/CreditCard.java", "backend/src/main/java/com/porganization/finance/cards/CardStatement.java", "backend/src/main/java/com/porganization/finance/cards/StatementResolver.java", "backend/src/main/java/com/porganization/finance/cards/CreditCardController.java"],
    "dependencias": ["F03"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Cartão com fechamento dia 5 e vencimento dia 12: compra em 04/10 vai para a fatura que vence 12/10; compra em 05/10 vai para a que vence 12/11." },
      { "id": "CA2", "descricao": "Fechamento em dia inexistente no mês (31) usa o último dia do mês." },
      { "id": "CA3", "descricao": "Compra no cartão não altera saldo de conta até o pagamento da fatura." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/finance/cards/StatementResolverTest.java", "cenario": "Dado closing 5 e due 12, então resolve(2026-10-04).due == 2026-10-12 e resolve(2026-10-05).due == 2026-11-12." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/finance/cards/StatementResolverTest.java", "cenario": "Dado closing 31, então o fechamento de fevereiro/2027 é 2027-02-28." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/cards/CreditCardIT.java", "cenario": "Dado compra de 150.00 no cartão, então o saldo da conta de pagamento continua igual e a fatura soma 150.00." }
    ]
  },
  {
    "id": "F06",
    "etapa": "4-financas",
    "titulo": "Compras parceladas",
    "acao": "Permitir compra no cartão com installments N (1..48): criar N transações ligadas por purchase_id, cada uma na fatura do mês correspondente, dividindo o valor em centavos com o resto na primeira parcela; excluir a compra remove todas as parcelas.",
    "story": "Como Pedro, quero lançar uma compra parcelada e ver cada parcela nas faturas futuras.",
    "arquivos": ["backend/src/main/java/com/porganization/finance/cards/InstallmentCalculator.java", "backend/src/main/java/com/porganization/finance/cards/CardPurchaseService.java", "backend/src/main/resources/db/migration/V12__installments.sql"],
    "dependencias": ["F05"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "100.00 em 3x gera 33.34, 33.33, 33.33 e a soma é exatamente 100.00." },
      { "id": "CA2", "descricao": "Cada parcela cai em uma fatura consecutiva, com descrição 'Loja (2/3)'." },
      { "id": "CA3", "descricao": "Excluir a compra remove todas as parcelas das faturas." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/finance/cards/InstallmentCalculatorTest.java", "cenario": "Dado 100.00 e 3, então [33.34, 33.33, 33.33]; teste parametrizado com 0.10 em 3x e 999.99 em 12x verifica soma exata." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/cards/CardPurchaseIT.java", "cenario": "Dado compra em 01/10 em 3x (fechamento 5), então faturas out, nov, dez têm uma parcela cada, com '(1/3)', '(2/3)', '(3/3)'." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/cards/CardPurchaseIT.java", "cenario": "Dado a compra acima, quando DELETE /purchases/{id}, então as 3 faturas ficam com total 0.00." }
    ]
  },
  {
    "id": "F07",
    "etapa": "4-financas",
    "titulo": "Consulta e pagamento de fatura",
    "acao": "Criar GET /api/finance/cards/{id}/statements?month=YYYY-MM (itens, total, status, limite disponível) e POST /statements/{id}/pay que cria um EXPENSE na conta de pagamento e marca PAID; faturas passam a CLOSED automaticamente após a data de fechamento (calculado na leitura).",
    "story": "Como Pedro, quero ver a fatura do mês, quanto do limite usei e registrar o pagamento.",
    "arquivos": ["backend/src/main/java/com/porganization/finance/cards/StatementService.java", "backend/src/main/java/com/porganization/finance/cards/StatementController.java", "backend/src/main/java/com/porganization/finance/cards/dto/StatementResponse.java"],
    "dependencias": ["F06"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Limite disponível = limite - soma de todas as parcelas de faturas não pagas." },
      { "id": "CA2", "descricao": "Pagar a fatura cria gasto do valor total na conta de pagamento e status vira PAID; pagar de novo responde 409." },
      { "id": "CA3", "descricao": "Após a data de fechamento o status retornado é CLOSED e novas compras vão para a próxima fatura." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/cards/StatementIT.java", "cenario": "Dado limite 3000.00 e compra 100.00 em 3x, então disponível == 2900.00; após pagar a 1ª fatura, 2933.34." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/cards/StatementIT.java", "cenario": "Dado fatura 450.00, quando pay, então conta reduz 450.00 e status PAID; segundo pay, então 409." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/cards/StatementIT.java", "cenario": "Dado Clock em 06/10 com fechamento 05, então fatura de outubro vem CLOSED." }
    ]
  },
  {
    "id": "F08",
    "etapa": "4-financas",
    "titulo": "Gastos e rendas fixos recorrentes",
    "acao": "Criar recurring_transactions (template com tipo, valor, conta ou cartão, categoria, day_of_month, start/end) e RecurringGenerator idempotente que cria as transações do mês (paid=false) quando o mês é consultado ou pelo job diário; editar o template afeta só meses ainda não gerados (a F22 muda isso: editar leva a mudança também às ocorrências em aberto).",
    "story": "Como Pedro, quero cadastrar aluguel, assinaturas e salário uma vez e vê-los todo mês.",
    "arquivos": ["backend/src/main/resources/db/migration/V13__recurring_transactions.sql", "backend/src/main/java/com/porganization/finance/recurring/RecurringTransaction.java", "backend/src/main/java/com/porganization/finance/recurring/RecurringGenerator.java", "backend/src/main/java/com/porganization/finance/recurring/RecurringController.java"],
    "dependencias": ["F05"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Gerar o mesmo mês duas vezes não duplica lançamentos (unique recurring_id + month)." },
      { "id": "CA2", "descricao": "day_of_month 31 em fevereiro gera no último dia." },
      { "id": "CA3", "descricao": "Recorrente no cartão cai na fatura correta via StatementResolver." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/recurring/RecurringGeneratorIT.java", "cenario": "Dado template de aluguel, quando generate(2026-10) duas vezes, então 1 transação em outubro." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/finance/recurring/RecurringGeneratorTest.java", "cenario": "Dado day 31, então dateFor(2027-02) == 2027-02-28." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/recurring/RecurringGeneratorIT.java", "cenario": "Dado assinatura 39.90 no cartão dia 7 com fechamento 5, então vai para a fatura que vence no mês seguinte." }
    ]
  },
  {
    "id": "F09",
    "etapa": "4-financas",
    "titulo": "Orçamento por categoria com alerta",
    "acao": "Criar budgets (category_id, month ou recorrente mensal, amount) e GET /api/finance/budgets?month= com gasto realizado (contas + cartão pela data da compra), percentual e nível de alerta OK (<80%), ATENCAO (80-99%), ESTOURADO (>=100%).",
    "story": "Como Pedro, quero limitar quanto gasto por categoria e ser avisado quando estiver perto do limite.",
    "arquivos": ["backend/src/main/resources/db/migration/V14__budgets.sql", "backend/src/main/java/com/porganization/finance/budgets/Budget.java", "backend/src/main/java/com/porganization/finance/budgets/BudgetService.java", "backend/src/main/java/com/porganization/finance/budgets/BudgetController.java"],
    "dependencias": ["F07"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Orçamento de 500.00 com 400.00 gastos retorna 80% e ATENCAO; com 500.00 retorna ESTOURADO." },
      { "id": "CA2", "descricao": "Compras no cartão contam no mês da compra, não no da fatura." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/finance/budgets/BudgetServiceTest.java", "cenario": "Teste parametrizado: (500.00, 399.99)→OK, (500.00, 400.00)→ATENCAO, (500.00, 500.00)→ESTOURADO." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/budgets/BudgetIT.java", "cenario": "Dado compra de 100.00 no cartão em 20/10 (fatura de novembro), então o orçamento de outubro conta 100.00." }
    ]
  },
  {
    "id": "F10",
    "etapa": "4-financas",
    "titulo": "Metas de economia",
    "acao": "Criar savings_goals (name, target_amount, target_date, account_id opcional) e goal_contributions (amount, date); GET com progresso (%), valor que falta e aporte mensal necessário até o prazo.",
    "story": "Como Pedro, quero definir metas de economia e acompanhar quanto falta e quanto guardar por mês.",
    "arquivos": ["backend/src/main/resources/db/migration/V15__savings_goals.sql", "backend/src/main/java/com/porganization/finance/goals/SavingsGoal.java", "backend/src/main/java/com/porganization/finance/goals/GoalService.java", "backend/src/main/java/com/porganization/finance/goals/GoalController.java"],
    "dependencias": ["F01"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Meta de 6000.00 com aportes de 1500.00 mostra 25% e faltam 4500.00." },
      { "id": "CA2", "descricao": "Aporte mensal necessário = falta / meses restantes (arredondado para cima no centavo); prazo vencido mostra o valor total que falta." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/goals/GoalIT.java", "cenario": "Dado meta 6000.00 e aportes 1000.00 + 500.00, então progress 25.00 e remaining 4500.00." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/finance/goals/GoalServiceTest.java", "cenario": "Dado falta 1000.00 e 3 meses, então 333.34; dado prazo no passado, então 1000.00." }
    ]
  },
  {
    "id": "F11",
    "etapa": "4-financas",
    "titulo": "API do dashboard financeiro",
    "acao": "Criar GET /api/finance/dashboard?month= com saldo total das contas, renda x gasto do mês, gasto por categoria, faturas abertas por cartão, orçamentos em alerta, progresso das metas e evolução dos últimos 6 meses.",
    "story": "Como Pedro, quero um resumo do mês em um só lugar.",
    "arquivos": ["backend/src/main/java/com/porganization/finance/dashboard/DashboardService.java", "backend/src/main/java/com/porganization/finance/dashboard/DashboardController.java", "backend/src/main/java/com/porganization/finance/dashboard/DashboardResponse.java"],
    "dependencias": ["F08", "F09", "F10"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Os números do dashboard batem com os endpoints individuais para o mesmo cenário." },
      { "id": "CA2", "descricao": "A série de 6 meses traz meses sem movimento com 0.00." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/dashboard/DashboardIT.java", "cenario": "Dado cenário fixo (2 contas, 5 transações, 1 cartão parcelado, 1 orçamento, 1 meta), então cada campo do dashboard é igual ao do endpoint correspondente." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/finance/dashboard/DashboardIT.java", "cenario": "Dado movimento só em outubro, então a série de mai a out tem 6 pontos e 5 com 0.00." }
    ]
  },
  {
    "id": "F12",
    "etapa": "4-financas",
    "titulo": "Telas de contas e transações",
    "acao": "Criar FinanceService no Angular e as telas: lista de contas com saldo, lista de transações do mês com filtros (conta, categoria, tag, tipo) e navegação de mês, formulário rápido de transação (valor, descrição, categoria, conta, data) e transferência.",
    "story": "Como Pedro, quero lançar gastos rapidamente pelo celular e ver o extrato do mês.",
    "arquivos": ["frontend/src/app/features/finance/data/finance.service.ts", "frontend/src/app/features/finance/data/finance.model.ts", "frontend/src/app/features/finance/accounts/accounts.page.ts", "frontend/src/app/features/finance/transactions/transactions.page.ts", "frontend/src/app/features/finance/transactions/transaction-form.component.ts", "frontend/src/app/shared/money-input/money-input.component.ts"],
    "dependencias": ["F04", "B09"],
    "conceito_angular": "ControlValueAccessor: o MoneyInput é um componente próprio que funciona como campo de formulário (formControlName), exibindo 'R$ 1.234,56' e entregando '1234.56' ao form. Filtros ficam em query params da rota para o link ser compartilhável.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Digitar 123456 no campo de valor exibe 'R$ 1.234,56' e envia amount '1234.56'." },
      { "id": "CA2", "descricao": "Mudar filtros atualiza os query params e recarregar a página mantém os filtros." },
      { "id": "CA3", "descricao": "Salvar uma transação atualiza a lista e o saldo da conta sem recarregar." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/shared/money-input/money-input.component.spec.ts", "cenario": "Dado host com FormControl, quando digita '123456', então o input mostra 'R$ 1.234,56' e control.value == '1234.56'." },
      { "id": "T2", "criterio": "CA2", "tipo": "e2e", "arquivo": "frontend/e2e/finance-transactions.spec.ts", "cenario": "Dado filtro categoria Lazer, então a URL tem ?category=...; após reload, o filtro continua selecionado." },
      { "id": "T3", "criterio": "CA3", "tipo": "e2e", "arquivo": "frontend/e2e/finance-transactions.spec.ts", "cenario": "Dado conta com 1000,00, quando lança gasto de 50,00, então a linha aparece e o saldo mostra R$ 950,00." }
    ]
  },
  {
    "id": "F13",
    "etapa": "4-financas",
    "titulo": "Telas de cartão e faturas",
    "acao": "Criar tela de cartões (limite usado/disponível em barra), cadastro de cartão, lançamento de compra com número de parcelas e prévia das parcelas, e visão de fatura por mês com itens, total, status e botão Pagar.",
    "story": "Como Pedro, quero acompanhar a fatura do cartão e ver o impacto das parcelas.",
    "arquivos": ["frontend/src/app/features/finance/cards/cards.page.ts", "frontend/src/app/features/finance/cards/card-purchase-form.component.ts", "frontend/src/app/features/finance/cards/statement.page.ts"],
    "dependencias": ["F07", "F12"],
    "conceito_angular": "Rotas com parâmetros (/financas/cartoes/:id/faturas/:mes) lidos com input() via withComponentInputBinding().",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "A prévia das parcelas mostra os mesmos valores que a API vai gerar (resto na primeira)." },
      { "id": "CA2", "descricao": "Pagar a fatura pede confirmação e depois mostra status 'Paga'." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/features/finance/cards/card-purchase-form.component.spec.ts", "cenario": "Dado 100,00 em 3x, então a prévia lista 33,34 / 33,33 / 33,33." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/finance/cards/statement.page.spec.ts", "cenario": "Dado fatura CLOSED, quando clica Pagar e confirma, então POST /pay e o selo muda para 'Paga'." }
    ]
  },
  {
    "id": "F14",
    "etapa": "4-financas",
    "titulo": "Telas de fixos, orçamentos e metas",
    "acao": "Criar telas de lançamentos fixos (lista e formulário), orçamentos do mês (barra por categoria colorida por nível de alerta) e metas (card com progresso, falta e aporte mensal, botão de aporte).",
    "story": "Como Pedro, quero gerenciar meus fixos, orçamentos e metas em telas simples.",
    "arquivos": ["frontend/src/app/features/finance/recurring/recurring.page.ts", "frontend/src/app/features/finance/budgets/budgets.page.ts", "frontend/src/app/features/finance/goals/goals.page.ts"],
    "dependencias": ["F11", "F12"],
    "conceito_angular": "Pipes personalizados: um pipe budgetLevel transforma o nível de alerta em classe CSS e texto, deixando o template limpo.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Barra de orçamento fica verde em OK, amarela em ATENCAO e vermelha em ESTOURADO." },
      { "id": "CA2", "descricao": "Registrar aporte atualiza o progresso da meta na tela." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "frontend/src/app/features/finance/budgets/budget-level.pipe.spec.ts", "cenario": "Dado 'ATENCAO', então transform retorna 'budget--warn'; 'ESTOURADO', 'budget--over'." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/finance/goals/goals.page.spec.ts", "cenario": "Dado meta 25%, quando aporte de 1500,00 e a API devolve 50%, então a barra mostra 50%." }
    ]
  },
  {
    "id": "F15",
    "etapa": "4-financas",
    "titulo": "Dashboard financeiro na tela",
    "acao": "Criar FinanceDashboardPage com cards de saldo total e renda x gasto, gráfico de pizza de gastos por categoria e gráfico de barras dos últimos 6 meses (Chart.js via ng2-charts), lista de faturas abertas e alertas de orçamento.",
    "story": "Como Pedro, quero bater o olho e entender como está meu mês.",
    "arquivos": ["frontend/src/app/features/finance/dashboard/finance-dashboard.page.ts", "frontend/src/app/features/finance/dashboard/charts/category-chart.component.ts", "frontend/src/app/features/finance/dashboard/charts/monthly-chart.component.ts"],
    "dependencias": ["F14"],
    "conceito_angular": "Integração de biblioteca externa em componente: os dados vêm por input() e um computed() monta a configuração do gráfico.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "O gráfico de categorias recebe as categorias e valores do dashboard, maiores primeiro." },
      { "id": "CA2", "descricao": "Mês sem dados mostra um estado vazio em vez de gráfico quebrado." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/features/finance/dashboard/charts/category-chart.component.spec.ts", "cenario": "Dado [{Lazer, 50}, {Moradia, 1200}], então chartData.labels == ['Moradia','Lazer']." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/finance/dashboard/finance-dashboard.page.spec.ts", "cenario": "Dado dashboard com byCategory vazio, então aparece 'Nenhum gasto neste mês' e nenhum <canvas>." }
    ]
  },
  {
    "id": "F16",
    "etapa": "4-financas",
    "titulo": "Tela Hoje: seção de finanças",
    "acao": "Incluir no GET /api/today: fixos e faturas que vencem hoje ou nos próximos 3 dias, orçamentos em ATENCAO ou ESTOURADO e gasto do dia; criar a seção 'Finanças' na TodayPage com lançamento rápido de gasto.",
    "story": "Como Pedro, quero ver na tela Hoje o que vence e se algum orçamento está estourando.",
    "arquivos": ["backend/src/main/java/com/porganization/today/TodayService.java", "backend/src/main/java/com/porganization/today/TodayResponse.java", "frontend/src/app/features/today/sections/today-finance.component.ts"],
    "dependencias": ["F11", "E11"],
    "conceito_angular": "Reuso entre features: a seção importa o TransactionFormComponent standalone da feature de finanças em modo compacto, configurado por input(), sem duplicar o formulário.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Fatura com vencimento em 2 dias e não paga aparece em finance.dueSoon." },
      { "id": "CA2", "descricao": "Seção mostra alerta vermelho para orçamento ESTOURADO." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/today/TodayControllerIT.java", "cenario": "Dado hoje 10/10 e fatura vencendo 12/10 OPEN, então finance.dueSoon contém a fatura; se PAID, não contém." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/today/sections/today-finance.component.spec.ts", "cenario": "Dado budget Lazer ESTOURADO, então existe elemento .alert--over com 'Lazer'." }
    ]
  }
]
```

### Etapa 4 (ajuste): Agendados

Ajuste pedido depois da etapa 4, decidido na sessão de 2026-09-30: os fixos (F08) viram agendados, com data calculada por regra de dia útil e confirmação no dia.

- Regras de data: dia fixo do mês (se cair em dia não útil: manter, antecipar ou adiar), N-ésimo dia útil do mês ou último dia útil.
- Dia útil: segunda a sexta, menos os feriados nacionais fixos e os móveis bancários (Carnaval, Sexta-feira Santa, Corpus Christi), calculados pela Páscoa.
- Cada ocorrência em conta passa por: previsto → para confirmar (no dia) → atrasado (se ninguém agir) e termina em confirmado (valor e data real ajustáveis), remarcado (qualquer data futura) ou cancelado. A regra nunca muda por causa de uma ocorrência; dá para confirmar antes da data.
- Só entra no saldo o que foi confirmado. Agendado no cartão continua indo direto para a fatura.
- Tela "Agendados" no lugar de "Fixos"; "Para confirmar" na tela Hoje; aviso opcional num horário único do usuário (padrão 09:00).
- Resumo e tela Hoje com saldo por conta, total e previsto do fim do mês.
- Vem antes da Etapa 6; as migrações seguem a ordem real (V23 e V24 aqui, V25 e V26 nas tarefas).

```json
[
  {
    "id": "F17",
    "etapa": "4-financas",
    "titulo": "Calendário de dias úteis",
    "acao": "Criar BusinessCalendar (função pura): dia útil é segunda a sexta menos os feriados nacionais fixos (1/1, 21/4, 1/5, 7/9, 12/10, 2/11, 15/11, 20/11, 25/12) e os móveis bancários calculados pela Páscoa (Carnaval segunda e terça, Sexta-feira Santa, Corpus Christi). Operações: isBusinessDay, nthBusinessDay(mês, n), lastBusinessDay(mês) e adjust(data, MANTER | ANTECIPAR | ADIAR).",
    "story": "Como Pedro, quero que o sistema saiba qual é o 5º dia útil do mês, pulando fins de semana e feriados.",
    "arquivos": [
      "backend/src/main/java/com/porganization/finance/calendar/BusinessCalendar.java",
      "backend/src/main/java/com/porganization/finance/calendar/Holidays.java"
    ],
    "dependencias": [],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "A Páscoa e os feriados móveis saem certos para qualquer ano (2026: Carnaval 16 e 17/2, Sexta-feira Santa 3/4, Corpus Christi 4/6)."
      },
      {
        "id": "CA2",
        "descricao": "O N-ésimo e o último dia útil do mês pulam fins de semana e feriados; N maior que os dias úteis do mês é erro."
      },
      {
        "id": "CA3",
        "descricao": "Ajuste de uma data não útil: ANTECIPAR vai para o dia útil anterior, ADIAR para o seguinte, MANTER não muda; data útil nunca muda."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/finance/calendar/HolidaysTest.java",
        "cenario": "Páscoa de 2025, 2026 e 2027 = 20/4, 5/4 e 28/3; em 2026, 16/2, 17/2, 3/4 e 4/6 são feriados e 18/2 (quarta de cinzas) não."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/finance/calendar/BusinessCalendarTest.java",
        "cenario": "5º dia útil: out/2026 = 07/10; nov/2026 = 09/11 (pula sáb 7, dom 8 e Finados 2/11); último dia útil de fev/2026 = 27/02; 25º dia útil de fev → erro."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/finance/calendar/BusinessCalendarTest.java",
        "cenario": "Dia 20/09/2026 (domingo): ANTECIPAR → 18/09, ADIAR → 21/09, MANTER → 20/09; 22/09 (terça) igual nos três."
      }
    ]
  },
  {
    "id": "F18",
    "etapa": "4-financas",
    "titulo": "Agendados: regras de data e estado das ocorrências",
    "acao": "Evoluir os fixos (F08) para agendados (V23): regra de data DIA_DO_MES (com ajuste MANTER/ANTECIPAR/ADIAR se cair em dia não útil), DIA_UTIL (N-ésimo, ex.: 5º) ou ULTIMO_DIA_UTIL, calculada pelo BusinessCalendar ao gerar a ocorrência do mês. Cada ocorrência em conta tem estado: PREVISTO (data futura), PARA_CONFIRMAR (hoje), ATRASADO (data passada sem ação), CONFIRMADO (pago/recebido), REMARCADO (nova data, com a original guardada) e CANCELADO. Ocorrência no cartão continua indo direto para a fatura, sem confirmação. A regra nunca muda por causa de uma ocorrência.",
    "story": "Como Pedro, quero cadastrar 'salário de R$ X no Bradesco no 5º dia útil' e ver a data certa em cada mês.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V23__scheduled_rules.sql",
      "backend/src/main/java/com/porganization/finance/recurring/RecurringTransaction.java",
      "backend/src/main/java/com/porganization/finance/recurring/RecurringGenerator.java",
      "backend/src/main/java/com/porganization/finance/recurring/OccurrenceStatus.java"
    ],
    "dependencias": [
      "F17",
      "F08"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Agendado 'DIA_UTIL 5' gera a ocorrência de out/2026 em 07/10 e a de nov/2026 em 09/11; 'DIA_DO_MES 20 ANTECIPAR' em set/2026 cai em 18/09."
      },
      {
        "id": "CA2",
        "descricao": "O estado sai da data e do que foi feito: futura = PREVISTO, hoje = PARA_CONFIRMAR, passada sem ação = ATRASADO; confirmada, remarcada ou cancelada mantém o estado da ação."
      },
      {
        "id": "CA3",
        "descricao": "Ocorrência que não é CONFIRMADO não entra no saldo da conta."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/ScheduledRulesIT.java",
        "cenario": "Dado o salário DIA_UTIL 5 e o aluguel DIA_DO_MES 20 ANTECIPAR, quando gera out, nov e set/2026, então as datas são 07/10, 09/11 e 18/09."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/OccurrenceStatusTest.java",
        "cenario": "Data 07/10 com hoje 06/10 → PREVISTO; hoje 07/10 → PARA_CONFIRMAR; hoje 08/10 → ATRASADO; com confirmação → CONFIRMADO em qualquer dia."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/ScheduledRulesIT.java",
        "cenario": "Conta com saldo 1000,00 e salário de 3000,00 previsto para hoje → saldo continua 1000,00."
      }
    ]
  },
  {
    "id": "F19",
    "etapa": "4-financas",
    "titulo": "Confirmar, remarcar e cancelar ocorrências",
    "acao": "Criar GET /api/finance/scheduled?month= (ocorrências do mês com estado, previstas e já tratadas) e as ações POST /api/finance/scheduled/{id}/confirm {amount?, date?} (padrão: valor previsto e hoje; pode ser antes da data), /reschedule {date} (qualquer dia a partir de amanhã, com aviso se passar da próxima ocorrência da regra) e /skip (não vou receber/pagar este mês). As ações valem só para aquela ocorrência.",
    "story": "Como Pedro, quero confirmar que o salário caiu, ou dizer 'não recebi hoje, vou receber dia X'.",
    "arquivos": [
      "backend/src/main/java/com/porganization/finance/recurring/ScheduledController.java",
      "backend/src/main/java/com/porganization/finance/recurring/ScheduledService.java"
    ],
    "dependencias": [
      "F18"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Confirmar sem corpo marca a ocorrência como paga com o valor previsto e a data de hoje, e o saldo da conta sobe; com valor e data, usa os informados; a regra continua com o valor original."
      },
      {
        "id": "CA2",
        "descricao": "Remarcar muda a data só daquela ocorrência (estado REMARCADO, data original guardada); data de hoje ou passada responde 400; depois da próxima ocorrência da regra, responde 200 com aviso."
      },
      {
        "id": "CA3",
        "descricao": "Cancelar tira a ocorrência do mês e do previsto sem apagar o histórico; ação em ocorrência já confirmada ou cancelada responde 409."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/ScheduledIT.java",
        "cenario": "Salário 3200,00 para 07/10: confirm com {amount 3180,00, date 06/10} → transação paga de 3180,00 em 06/10, saldo +3180,00 e a regra continua com 3200,00."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/ScheduledIT.java",
        "cenario": "Hoje 07/10: reschedule para 10/10 → REMARCADO com data 10/10 e original 07/10; para 07/10 → 400; para 10/11 (depois da ocorrência de nov) → 200 com warning."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/ScheduledIT.java",
        "cenario": "skip → estado CANCELADO e fora do previsto; confirm ou skip de novo → 409."
      }
    ]
  },
  {
    "id": "F20",
    "etapa": "4-financas",
    "titulo": "Telas de agendados e 'para confirmar' na tela Hoje",
    "acao": "A aba 'Fixos' vira 'Agendados': lista do mês agrupada por estado (atrasados, para hoje, próximos, já tratados) com os botões Recebi/Paguei (com valor e data editáveis), Remarcar e Não vou receber/pagar, e o cadastro com a regra de data (dia do mês com ajuste, N-ésimo dia útil, último dia útil) mostrando a próxima data calculada. Na tela Hoje, a seção Finanças ganha 'Para confirmar' (hoje e atrasados). Aviso opcional pelos canais das Configurações num horário único escolhido pelo usuário (padrão 09:00, V24), um por dia, listando o que há para confirmar.",
    "story": "Como Pedro, quero ver no dia o que devia entrar ou sair e confirmar com um toque.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V24__scheduled_notice_time.sql",
      "backend/src/main/java/com/porganization/finance/recurring/ScheduledNoticeService.java",
      "frontend/src/app/features/finance/recurring/scheduled.page.ts",
      "frontend/src/app/features/finance/recurring/recurring-form.dialog.ts",
      "frontend/src/app/features/today/sections/today-finance.component.ts"
    ],
    "dependencias": [
      "F19",
      "F16",
      "I04"
    ],
    "conceito_angular": "Formulário dinâmico: os campos da regra de data mudam conforme o tipo escolhido (dia do mês + ajuste, ou N-ésimo dia útil), com validadores trocados em tempo de execução e a próxima data calculada num computed().",
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "O cadastro com '5º dia útil' mostra a próxima data calculada; trocar o tipo de regra troca os campos e as validações."
      },
      {
        "id": "CA2",
        "descricao": "Na tela Hoje, uma ocorrência para hoje ou atrasada aparece em 'Para confirmar'; 'Recebi' chama o confirm e ela sai da lista."
      },
      {
        "id": "CA3",
        "descricao": "Com o aviso ligado às 09:00, o primeiro cron a partir das 09:00 manda um só aviso listando os itens para confirmar; sem itens, não manda."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/finance/recurring/recurring-form.dialog.spec.ts",
        "cenario": "Escolher 'N-ésimo dia útil' com N=5 mostra o campo N e esconde o dia do mês; o POST leva {ruleType: 'BUSINESS_DAY', businessDay: 5}."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/today/sections/today-finance.component.spec.ts",
        "cenario": "Dado o salário ATRASADO, clicar 'Recebi' faz POST /confirm e a linha some de 'Para confirmar'."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/ScheduledNoticeIT.java",
        "cenario": "Aviso às 09:00 e 2 itens para confirmar: às 08:55 → 0 envios; às 09:02 → 1 com os 2 itens; às 09:07 → continua 1; sem itens → 0."
      }
    ]
  },
  {
    "id": "F21",
    "etapa": "4-financas",
    "titulo": "Saldo por conta e previsto do fim do mês",
    "acao": "No dashboard (GET /api/finance/dashboard) e na seção Finanças do GET /api/today: saldo de cada conta ativa, total e previsto para o fim do mês = saldo + a receber − a pagar, contando as ocorrências em conta do mês ainda não confirmadas nem canceladas (previstas, para hoje, atrasadas e remarcadas para dentro do mês). Mostrar no Resumo e na tela Hoje: 'R$ X no Bradesco · R$ Y no Nubank', o total e o previsto.",
    "story": "Como Pedro, quero ver quanto tenho em cada conta e com quanto devo fechar o mês.",
    "arquivos": [
      "backend/src/main/java/com/porganization/finance/dashboard/DashboardService.java",
      "backend/src/main/java/com/porganization/finance/today/FinanceTodayService.java",
      "frontend/src/app/features/finance/dashboard/finance-dashboard.page.html",
      "frontend/src/app/features/today/sections/today-finance.component.ts"
    ],
    "dependencias": [
      "F18",
      "F11"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "O previsto soma o que falta receber, subtrai o que falta pagar e ignora confirmados e cancelados."
      },
      {
        "id": "CA2",
        "descricao": "Ocorrência remarcada para o mês seguinte sai do previsto deste mês."
      },
      {
        "id": "CA3",
        "descricao": "Resumo e tela Hoje mostram o saldo de cada conta ativa e o total com os mesmos números da tela Contas."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/dashboard/ForecastIT.java",
        "cenario": "Saldo 1000,00, salário de 3000,00 atrasado, aluguel de 1200,00 previsto e internet de 100,00 já paga → previsto 2800,00."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/dashboard/ForecastIT.java",
        "cenario": "Salário remarcado de 30/10 para 03/11 → previsto de outubro 1000,00 − 1200,00 = −200,00."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/today/sections/today-finance.component.spec.ts",
        "cenario": "Dado Bradesco 1500,00 e Nubank 300,00, então aparecem 'R$ 1.500,00' e 'R$ 300,00' por conta, o total 'R$ 1.800,00' e o previsto."
      }
    ]
  },
  {
    "id": "F22",
    "etapa": "4-financas",
    "titulo": "Editar ou excluir agendado atualiza as ocorrências em aberto",
    "acao": "Ao editar um agendado, as ocorrências ainda em aberto (não confirmadas) recebem a regra nova (data), valor, descrição, categoria e conta/cartão; a remarcada à mão mantém a data escolhida; a que sai do período é removida e o mês volta a ser gerado se o período o incluir de novo. Ao excluir, as ocorrências em aberto saem junto; as confirmadas ficam no extrato.",
    "story": "Como Pedro, quero corrigir o dia útil ou o início de um agendado e ver a mudança no mês, sem dinheiro em dobro ao excluir e recriar.",
    "arquivos": [
      "backend/src/main/java/com/porganization/finance/recurring/RecurringGenerator.java",
      "backend/src/main/java/com/porganization/finance/recurring/RecurringService.java",
      "frontend/src/app/features/finance/recurring/recurring-form.dialog.ts"
    ],
    "dependencias": [
      "F18",
      "F19"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Editar a regra ou o valor muda a data e o valor das ocorrências em aberto; confirmadas não mudam e remarcadas mantêm a data escolhida."
      },
      {
        "id": "CA2",
        "descricao": "Mudar o início para um mês depois tira a ocorrência em aberto do mês que saiu; voltar o início gera o mês de novo, uma vez só."
      },
      {
        "id": "CA3",
        "descricao": "Excluir o agendado remove as ocorrências em aberto e mantém as confirmadas; recriar não deixa o mês em dobro."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/RecurringEditIT.java",
        "cenario": "Salário no 5º dia útil (08/09 e 07/10) editado para o 3º dia útil e R$ 1.100 → 03/09 e 05/10 com R$ 1.100; setembro já confirmado continua 08/09 com R$ 1.000 e outubro remarcado para 20/10 continua em 20/10."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/RecurringEditIT.java",
        "cenario": "Início de 2026-09 para 2026-10 → setembro vazio; de volta para 2026-09 → uma ocorrência em 08/09."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/RecurringEditIT.java",
        "cenario": "Setembro confirmado, excluir o agendado → extrato só com os R$ 1.000 recebidos; recriar desde outubro → uma ocorrência em outubro."
      }
    ]
  },
  {
    "id": "F24",
    "etapa": "4-financas",
    "titulo": "Assinaturas no cartão aparentes",
    "acao": "A assinatura no cartão já existia (agendado de gasto com cardId, F08/F21/F22), mas escondida no fim do 'Onde cai' de Agendados. Tela Cartões: cada cartão ganha o botão 'Nova assinatura' (abre o formulário do agendado já com o cartão, só gasto, dia de hoje como dia da cobrança) e o bloco 'Assinaturas' com as que ainda cobram (nextDate não nulo), dia e próxima data, valor e o total por mês; clicar edita. Formulário: título 'Nova/Editar assinatura' quando o destino é cartão, exemplos de streaming, 'Onde cai' em grupos Contas e Cartões de crédito (assinatura), dica para cadastrar cartão quando não há nenhum. Agendados: regra no cartão com ícone de assinatura. Fatura: StatementItem ganha recurringId e o item mostra o selo 'assinatura'.",
    "story": "Como Pedro, quero cadastrar e ver as assinaturas que pago no cartão direto na tela do cartão.",
    "arquivos": [
      "backend/src/main/java/com/porganization/finance/cards/CardDtos.java",
      "backend/src/main/java/com/porganization/finance/cards/StatementService.java",
      "frontend/src/app/features/finance/cards/cards.page.ts",
      "frontend/src/app/features/finance/cards/statement.page.ts",
      "frontend/src/app/features/finance/recurring/recurring-form.dialog.ts",
      "frontend/src/app/features/finance/recurring/recurring.page.ts"
    ],
    "dependencias": [
      "F08",
      "F21",
      "F22"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "'Nova assinatura' no cartão abre o formulário com título 'Nova assinatura', sem a opção Renda, com o cartão escolhido e o dia de hoje; salvar manda POST /recurring com type EXPENSE e o cardId. O item gerado na fatura traz recurringId e aparece com o selo 'assinatura'."
      },
      {
        "id": "CA2",
        "descricao": "O cartão lista as assinaturas que ainda cobram (as encerradas e as de conta ficam de fora), com 'todo dia N · próxima dd/mm', o valor e o total por mês."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/RecurringGeneratorIT.java",
        "cenario": "Agendado 'Streaming' no cartão → o item da fatura de 2026-11 tem recurringId."
      },
      {
        "id": "T2",
        "criterio": "CA1",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/finance/recurring/recurring-form.dialog.spec.ts",
        "cenario": "Com cardId: 'Nova assinatura', sem 'Renda', dia de hoje, POST com cardId 'nubank' e accountId null."
      },
      {
        "id": "T3",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/finance/cards/cards.page.spec.ts",
        "cenario": "Netflix 39,90 + Spotify 21,90 ativas, uma encerrada e um aluguel em conta → bloco com as duas e 61,80/mês; 'Nova assinatura' abre o diálogo com { cardId }."
      },
      {
        "id": "T4",
        "criterio": "CA1",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/finance-cards.spec.ts",
        "cenario": "Nova assinatura 'Netflix' 39,90 pelo cartão Nubank → aparece no bloco Assinaturas com R$ 39,90/mês."
      }
    ]
  },
  {
    "id": "F25",
    "etapa": "4-financas",
    "titulo": "Assinatura no cartão sem dia de pagamento",
    "acao": "Assinatura no cartão é paga junto com a fatura, então não faz sentido perguntar dia de pagamento. API: agendado com cardId ignora a regra recebida e grava DAY_OF_MONTH dia 1, sem ajuste de dia útil (uma cobrança por mês = uma por fatura). Formulário: com destino cartão somem 'Quando', dia, ajuste e a prévia de datas; a dica diz que entra em toda fatura e é paga com ela; ao trocar o destino para cartão a regra escondida vira dia 1 para não travar a validação. Cartões: cada assinatura mostra a fatura em que a próxima cobrança entra ('próxima: fatura de dezembro de 2026'). Agendados: regra no cartão mostra 'toda fatura'.",
    "story": "Como Pedro, quero que a assinatura no cartão só entre na fatura, sem eu ter que escolher dia de pagamento.",
    "arquivos": [
      "backend/src/main/java/com/porganization/finance/recurring/RecurringService.java",
      "frontend/src/app/features/finance/recurring/recurring-form.dialog.ts",
      "frontend/src/app/features/finance/recurring/recurring.page.ts",
      "frontend/src/app/features/finance/cards/cards.page.ts"
    ],
    "dependencias": [
      "F24"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "POST /recurring com cardId e qualquer regra (ou nenhuma) grava DAY_OF_MONTH dia 1 e gera uma cobrança em cada fatura, mês a mês."
      },
      {
        "id": "CA2",
        "descricao": "O formulário com destino cartão não mostra 'Quando' nem dia; manda dia 1; o cartão mostra a fatura da próxima cobrança e Agendados mostra 'toda fatura'."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/finance/recurring/RecurringGeneratorIT.java",
        "cenario": "Spotify 21,90 no cartão com ruleType BUSINESS_DAY → resposta DAY_OF_MONTH dia 1; gerar outubro e novembro → 2 faturas com 21,90 cada."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/finance/recurring/recurring-form.dialog.spec.ts",
        "cenario": "Aberto pelo cartão: sem 'Quando' e 'Dia do mês'; POST com ruleType DAY_OF_MONTH e dayOfMonth 1."
      },
      {
        "id": "T3",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/finance/cards/cards.page.spec.ts",
        "cenario": "Próxima cobrança em 07/11 com fechamento dia 5 → 'próxima: fatura de dezembro de 2026'."
      }
    ]
  }
]
```

### Etapa 5: Integrações (lembretes, e-mail e Google Calendar)

Observação importante: no plano gratuito o Render desliga a API após um tempo sem acesso, então um `@Scheduled` interno não é confiável para lembretes. As specs abaixo usam um endpoint de disparo protegido por segredo, chamado a cada 5 minutos por um cron externo (ex.: cron-job.org ou `pg_cron` + `pg_net` do Supabase). Se a API ficar num plano sempre ligado, o mesmo serviço pode ser chamado por `@Scheduled`.

```json
[
  {
    "id": "I01",
    "etapa": "5-integracoes",
    "titulo": "Lembretes e disparo agendado",
    "acao": "Criar reminders (commitment_id, minutes_before, channels) e notification_log (reminder_id, occurrence_date, channel, sent_at, unique); criar ReminderDispatcher que encontra lembretes devidos na janela [agora-10min, agora] e POST /internal/reminders/dispatch protegido pelo header X-Cron-Secret.",
    "story": "Como Pedro, quero definir com quanto tempo de antecedência ser lembrado de um compromisso.",
    "arquivos": ["backend/src/main/resources/db/migration/V16__reminders.sql", "backend/src/main/java/com/porganization/notifications/Reminder.java", "backend/src/main/java/com/porganization/notifications/ReminderDispatcher.java", "backend/src/main/java/com/porganization/notifications/InternalCronController.java", "backend/src/main/java/com/porganization/notifications/NotificationChannel.java"],
    "dependencias": ["C05"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Compromisso às 15:00 com lembrete de 30 min é disparado por uma chamada entre 14:30 e 14:40, inclusive para ocorrências de recorrentes." },
      { "id": "CA2", "descricao": "Chamar o dispatch duas vezes não envia duplicado (notification_log único)." },
      { "id": "CA3", "descricao": "Sem o segredo correto o endpoint responde 401; ocorrência cancelada ou concluída não dispara." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/notifications/ReminderDispatcherIT.java", "cenario": "Dado Clock 14:31 e série diária às 15:00 com lembrete 30, então o canal fake recebe 1 notificação para a ocorrência de hoje." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/notifications/ReminderDispatcherIT.java", "cenario": "Dado o cenário acima, quando dispatch roda 2 vezes, então o canal fake recebeu 1 chamada." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/notifications/InternalCronControllerIT.java", "cenario": "Dado header ausente, então 401; dado ocorrência com done=true, então 0 notificações." }
    ]
  },
  {
    "id": "I02",
    "etapa": "5-integracoes",
    "titulo": "Lembrete por e-mail",
    "acao": "Adicionar spring-boot-starter-mail, spring-boot-starter-thymeleaf e GreenMail (teste) ao pom.xml. Implementar EmailChannel com Spring Mail (SMTP configurável por variáveis: MAIL_HOST, MAIL_USERNAME, MAIL_PASSWORD, MAIL_FROM) e template HTML simples com título, data, hora e link para o app; o e-mail do usuário vem de user_settings.email, preenchido pelo GET /api/me a partir do claim email (B04).",
    "story": "Como Pedro, quero receber no e-mail o lembrete dos compromissos importantes.",
    "arquivos": ["backend/src/main/java/com/porganization/notifications/email/EmailChannel.java", "backend/src/main/resources/templates/reminder-email.html", "backend/src/main/resources/application.yml", "backend/pom.xml"],
    "dependencias": ["I01"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "O e-mail chega com assunto 'Lembrete: <título> às <hora>' para o endereço do usuário." },
      { "id": "CA2", "descricao": "Falha no SMTP é registrada no log e não impede os demais lembretes do lote." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/notifications/email/EmailChannelIT.java", "cenario": "Dado GreenMail como SMTP de teste, quando envia lembrete de 'Dentista' às 15:00, então 1 mensagem com o assunto esperado para o e-mail do usuário." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/notifications/ReminderDispatcherTest.java", "cenario": "Dado 2 lembretes e JavaMailSender que lança na primeira chamada, então a segunda é enviada e o log tem a falha." }
    ]
  },
  {
    "id": "I03",
    "etapa": "5-integracoes",
    "titulo": "Lembrete no navegador (Web Push)",
    "acao": "Adicionar @angular/service-worker e Web Push com chaves VAPID: tabela push_subscriptions, endpoints POST/DELETE /api/push/subscriptions, PushChannel no backend (biblioteca nl.martijndwars:web-push + BouncyCastle; WireMock como dependência de teste) e botão 'Ativar notificações' nas Configurações.",
    "story": "Como Pedro, quero receber notificação no navegador ou celular mesmo com o app fechado.",
    "arquivos": ["frontend/ngsw-config.json", "frontend/src/app/core/push/push.service.ts", "frontend/src/app/features/settings/settings.page.ts", "backend/src/main/resources/db/migration/V17__push_subscriptions.sql", "backend/src/main/java/com/porganization/notifications/push/PushChannel.java", "backend/src/main/java/com/porganization/notifications/push/PushSubscriptionController.java"],
    "dependencias": ["I01"],
    "conceito_angular": "Service worker do Angular (SwPush): um script que roda fora da página e recebe notificações push mesmo com o app fechado.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Ativar notificações salva a assinatura no backend; desativar a remove." },
      { "id": "CA2", "descricao": "Assinatura que o provedor responde como expirada (404/410) é apagada automaticamente." },
      { "id": "CA3", "descricao": "Clicar na notificação abre o app na tela Hoje." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "frontend/src/app/core/push/push.service.spec.ts", "cenario": "Dado SwPush mockado devolvendo subscription, quando enable(), então POST /api/push/subscriptions com endpoint e keys; disable() faz DELETE." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/notifications/push/PushChannelIT.java", "cenario": "Dado WireMock simulando o push service com 410, quando envia, então a linha de push_subscriptions é removida." },
      { "id": "T3", "criterio": "CA3", "tipo": "e2e", "arquivo": "frontend/e2e/push.spec.ts", "cenario": "Dado evento notificationclick simulado no service worker com data.url '/hoje', então uma janela do app é aberta ou focada em /hoje (validar manualmente em produção também)." }
    ]
  },
  {
    "id": "I04",
    "etapa": "5-integracoes",
    "titulo": "Preferências de notificação e lembretes no formulário",
    "acao": "Adicionar em user_settings: canais padrão, antecedência padrão e horário do resumo diário; tela de Configurações para editá-los; no formulário e na criação rápida de compromisso, aplicar o lembrete padrão e permitir mudar ou remover.",
    "story": "Como Pedro, quero que meus compromissos já tenham lembrete padrão sem eu precisar configurar cada um.",
    "arquivos": ["backend/src/main/resources/db/migration/V18__notification_settings.sql", "backend/src/main/java/com/porganization/notifications/SettingsController.java", "frontend/src/app/features/settings/settings.page.ts", "frontend/src/app/features/commitments/form/commitment-form.dialog.ts"],
    "dependencias": ["I02", "I03", "C09"],
    "conceito_angular": "FormArray e valores iniciais vindos de serviço: os lembretes do compromisso são um FormArray pré-preenchido com o padrão das configurações (exposto como signal), e o usuário pode adicionar ou remover itens.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Compromisso criado pela quick add recebe o lembrete padrão (ex.: 30 min, push)." },
      { "id": "CA2", "descricao": "Remover o lembrete no formulário apaga o reminder daquele compromisso." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/commitments/CommitmentControllerIT.java", "cenario": "Dado settings com padrão 30/PUSH, quando POST de criação rápida, então existe reminder minutes_before=30 channels=[PUSH]." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/commitments/form/commitment-form.dialog.spec.ts", "cenario": "Dado compromisso com lembrete, quando remove e salva, então o body enviado tem reminders: []." }
    ]
  },
  {
    "id": "I05",
    "etapa": "5-integracoes",
    "titulo": "Resumo diário de estudos e finanças",
    "acao": "Criar DailyDigestService disparado pelo mesmo endpoint de cron no horário configurado: envia um push e/ou e-mail com compromissos do dia, revisões vencidas e contas ou faturas vencendo, reutilizando o TodayService; uma vez por dia por usuário.",
    "story": "Como Pedro, quero um lembrete de manhã com o que tenho no dia, o que revisar e o que pagar.",
    "arquivos": ["backend/src/main/java/com/porganization/notifications/DailyDigestService.java", "backend/src/main/resources/templates/daily-digest-email.html", "backend/src/main/java/com/porganization/notifications/InternalCronController.java"],
    "dependencias": ["I04", "F16"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Com horário 07:00, a primeira chamada de cron a partir das 07:00 envia o resumo; as seguintes no mesmo dia não." },
      { "id": "CA2", "descricao": "O conteúdo lista as contagens: N compromissos, N revisões, N vencimentos." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/notifications/DailyDigestIT.java", "cenario": "Dado Clock 06:55, então 0 envios; 07:02, então 1; 07:07, então continua 1." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/notifications/DailyDigestServiceTest.java", "cenario": "Dado TodayResponse com 2 compromissos, 3 revisões e 1 fatura, então o texto contém '2 compromissos', '3 revisões', '1 vencimento'." }
    ]
  },
  {
    "id": "I06",
    "etapa": "5-integracoes",
    "titulo": "Conectar Google Calendar (OAuth)",
    "acao": "Criar fluxo OAuth 2.0 authorization code com escopo calendar.events: GET /api/integrations/google/auth-url, callback que troca o code por tokens, guarda o refresh token criptografado (AES-GCM com chave em GOOGLE_TOKEN_KEY) em google_connections, e botão Conectar/Desconectar nas Configurações.",
    "story": "Como Pedro, quero conectar minha conta Google para meus compromissos aparecerem no Google Agenda.",
    "arquivos": ["backend/src/main/resources/db/migration/V19__google_connections.sql", "backend/src/main/java/com/porganization/integrations/google/GoogleOAuthController.java", "backend/src/main/java/com/porganization/integrations/google/GoogleOAuthService.java", "backend/src/main/java/com/porganization/integrations/google/TokenCrypto.java", "frontend/src/app/features/settings/google-calendar.component.ts"],
    "dependencias": ["I04"],
    "conceito_angular": "Navegação para fora do app e retorno: o botão Conectar leva para a URL do Google, e a rota de Configurações lê o query param de retorno (?google=ok|erro) via input() com withComponentInputBinding() para mostrar o resultado.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "O parâmetro state do OAuth é assinado e ligado ao usuário; state inválido no callback responde 400." },
      { "id": "CA2", "descricao": "O refresh token nunca é salvo em texto puro e nunca volta em resposta da API." },
      { "id": "CA3", "descricao": "Desconectar revoga o token no Google e apaga a conexão." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/integrations/google/GoogleOAuthIT.java", "cenario": "Dado WireMock como token endpoint, quando callback com state adulterado, então 400 e nenhuma conexão salva." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/integrations/google/TokenCryptoTest.java", "cenario": "Dado token 'abc', então encrypt != 'abc', decrypt(encrypt) == 'abc' e dois encrypts geram cifras diferentes." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/integrations/google/GoogleOAuthIT.java", "cenario": "Dado conexão existente, quando DELETE, então WireMock recebeu POST /revoke e a tabela não tem a linha." }
    ]
  },
  {
    "id": "I07",
    "etapa": "5-integracoes",
    "titulo": "Sincronizar do app para o Google Calendar",
    "acao": "Ao criar, editar ou excluir compromisso (incluindo recorrência convertida para RRULE e exceções), publicar evento no calendário escolhido via Google Calendar API, guardando google_event_id (migração V20 adiciona em commitments google_event_id text null e sync_pending boolean not null default false); usar evento de domínio após commit (@TransactionalEventListener) para não travar a resposta.",
    "story": "Como Pedro, quero que o que eu criar no app apareça automaticamente no Google Agenda.",
    "arquivos": ["backend/src/main/java/com/porganization/integrations/google/GoogleCalendarClient.java", "backend/src/main/java/com/porganization/integrations/google/CommitmentSyncListener.java", "backend/src/main/java/com/porganization/integrations/google/RRuleMapper.java", "backend/src/main/resources/db/migration/V20__google_sync_columns.sql"],
    "dependencias": ["I06"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Criar compromisso gera 1 evento no Google e guarda o id; editar faz PATCH no mesmo evento; excluir faz DELETE." },
      { "id": "CA2", "descricao": "RecurrenceRule semanal seg/qua até 31/12 vira 'RRULE:FREQ=WEEKLY;BYDAY=MO,WE;UNTIL=20261231T235959Z'." },
      { "id": "CA3", "descricao": "Falha na API do Google não impede salvar o compromisso; fica marcado sync_pending para nova tentativa no próximo cron." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/integrations/google/CommitmentSyncIT.java", "cenario": "Dado WireMock da Calendar API, quando cria, edita e exclui, então recebe POST, PATCH e DELETE com o mesmo eventId." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/integrations/google/RRuleMapperTest.java", "cenario": "Dado a regra descrita, então toRRule retorna exatamente a string esperada; também testa DAILY count=5 e MONTHLY." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/integrations/google/CommitmentSyncIT.java", "cenario": "Dado WireMock respondendo 500, quando POST compromisso, então 201 e o compromisso tem sync_pending=true; após cron com WireMock 200, sync_pending=false." }
    ]
  },
  {
    "id": "I08",
    "etapa": "5-integracoes",
    "titulo": "Importar do Google Calendar para o app",
    "acao": "No cron, buscar mudanças do calendário com syncToken (sincronização incremental) e criar, atualizar ou remover compromissos de origem GOOGLE; eventos criados pelo próprio app (marcados com extendedProperties.private.porganizationId) são ignorados para não duplicar; tratar 410 refazendo a sincronização completa.",
    "story": "Como Pedro, quero ver no app os eventos que criei direto no Google Agenda.",
    "arquivos": ["backend/src/main/java/com/porganization/integrations/google/GoogleImportService.java", "backend/src/main/resources/db/migration/V21__google_sync_state.sql", "backend/src/main/java/com/porganization/notifications/InternalCronController.java"],
    "dependencias": ["I07"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Evento novo no Google vira compromisso com source=GOOGLE; evento cancelado remove o compromisso." },
      { "id": "CA2", "descricao": "Evento que o app mesmo criou não é importado de volta." },
      { "id": "CA3", "descricao": "Resposta 410 (syncToken expirado) dispara sincronização completa sem duplicar." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/integrations/google/GoogleImportIT.java", "cenario": "Dado WireMock devolvendo 1 evento confirmado e depois status cancelled, então 1 compromisso GOOGLE e em seguida 0." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/integrations/google/GoogleImportIT.java", "cenario": "Dado evento com extendedProperties.private.porganizationId, então nenhum compromisso novo é criado." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/integrations/google/GoogleImportIT.java", "cenario": "Dado 410 no incremental e 2 eventos no full sync, com 1 já importado antes, então total de compromissos GOOGLE == 2." }
    ]
  }
]
```

### Etapa 6: Tarefas diárias

Hábitos que se repetem todo dia (ou em dias escolhidos da semana), marcados como feitos na tela Hoje. Decisões da sessão de 2026-09-30:

- Entidade própria, separada dos compromissos: sem horário na agenda e sem ir para o Google Calendar.
- Todos os dias por padrão, com opção de escolher dias da semana; mudar os dias vale de hoje em diante.
- Só feito ou não feito por dia (quantidade/meta fica para depois); marcar vale para hoje e os 7 dias anteriores.
- Tarefa criada hoje já vale hoje; dias antes da criação nunca contam.
- Arquivar mantém o histórico; excluir apaga tudo.
- Histórico: sequência atual e % de conclusão dos últimos 30 dias, contando só os dias devidos.
- Tela Hoje: seção logo depois de Compromissos, em ordem manual, feitas no fim riscadas, com progresso "N/M".
- Cada tarefa tem título, emoji opcional, dias da semana e lembrete opcional (canais padrão das Configurações, só se ainda não feita); o resumo diário conta as tarefas.
- Uma spec, uma branch, um PR, na ordem T01 → T05.

```json
[
  {
    "id": "T01",
    "etapa": "6-tarefas",
    "titulo": "API das tarefas diárias",
    "acao": "Criar daily_tasks (título, emoji opcional, ordem, arquivada, criada em), daily_task_schedules (dias da semana válidos a partir de uma data: mudar os dias vale de hoje em diante e o passado segue a regra da época) e daily_task_completions (tarefa, dia, único). Endpoints: CRUD em /api/tasks (padrão: todos os dias), PUT /api/tasks/order, PATCH {archived}, DELETE (apaga o histórico) e PUT/DELETE /api/tasks/{id}/completions/{data} para marcar e desmarcar; GET /api/tasks/day?date= devolve as tarefas devidas no dia com feito/não feito. Marcar só vale para hoje e os 7 dias anteriores, em dias devidos e a partir do dia de criação. 'Hoje' é o dia no fuso do usuário.",
    "story": "Como Pedro, quero cadastrar hábitos que repetem todo dia (ou em dias escolhidos) e marcar quando fiz.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V25__daily_tasks.sql",
      "backend/src/main/java/com/porganization/tasks/DailyTask.java",
      "backend/src/main/java/com/porganization/tasks/DailyTaskSchedule.java",
      "backend/src/main/java/com/porganization/tasks/DailyTaskService.java",
      "backend/src/main/java/com/porganization/tasks/DailyTaskController.java"
    ],
    "dependencias": [
      "B04"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Tarefa sem dias escolhidos vale todos os dias; com seg/qua/sex, GET /api/tasks/day de uma terça não a traz e de uma quarta traz."
      },
      {
        "id": "CA2",
        "descricao": "Tarefa criada hoje já aparece hoje (se hoje for dia dela); dias anteriores à criação nunca aparecem."
      },
      {
        "id": "CA3",
        "descricao": "Marcar e desmarcar é idempotente; marcar dia com mais de 7 dias, futuro, antes da criação ou fora dos dias da tarefa responde 400."
      },
      {
        "id": "CA4",
        "descricao": "Mudar os dias da semana vale de hoje em diante: um dia passado continua devido ou não pela regra que valia nele."
      },
      {
        "id": "CA5",
        "descricao": "Arquivada some do GET /day e mantém o histórico; excluída apaga tarefa, regras e marcações; tarefa de outro usuário responde 404."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/tasks/DailyTaskControllerIT.java",
        "cenario": "Dado 'Beber água' sem dias e 'Academia' seg/qua/sex, então /day de 2026-10-06 (terça) traz só 'Beber água' e de 2026-10-07 (quarta) traz as duas."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/tasks/DailyTaskControllerIT.java",
        "cenario": "Dado Clock em 07/10 e tarefa criada nesse dia, então /day de 07/10 a traz e /day de 06/10 não."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/tasks/DailyTaskControllerIT.java",
        "cenario": "PUT completion de hoje duas vezes → 1 linha; DELETE duas vezes → 0; data de 8 dias atrás, amanhã, anterior à criação ou terça para tarefa seg/qua/sex → 400."
      },
      {
        "id": "T4",
        "criterio": "CA4",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/tasks/DailyTaskScheduleTest.java",
        "cenario": "Dado regra seg/qua/sex desde 01/10 e todos os dias desde 08/10, então terça 07/10 não é devida e terça 14/10 é."
      },
      {
        "id": "T5",
        "criterio": "CA5",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/tasks/DailyTaskControllerIT.java",
        "cenario": "Arquivar → some do /day e as marcações continuam no banco; DELETE → nenhuma linha da tarefa nas três tabelas; GET da tarefa com outro usuário → 404."
      }
    ]
  },
  {
    "id": "T02",
    "etapa": "6-tarefas",
    "titulo": "Sequência e conclusão dos últimos 30 dias",
    "acao": "Criar TaskStats (função pura) e GET /api/tasks/stats: por tarefa, a sequência atual (dias devidos seguidos com a tarefa feita, terminando hoje se já feita ou ontem se hoje ainda está pendente) e a % de conclusão dos dias devidos nos últimos 30 dias. Só contam dias devidos pela regra da época e a partir da criação; hoje só entra na conta se já foi feito.",
    "story": "Como Pedro, quero ver há quantos dias mantenho cada hábito e quanto cumpri no último mês.",
    "arquivos": [
      "backend/src/main/java/com/porganization/tasks/TaskStats.java",
      "backend/src/main/java/com/porganization/tasks/DailyTaskController.java"
    ],
    "dependencias": [
      "T01"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Dia em que a tarefa não é devida não quebra nem soma na sequência (academia seg/qua/sex feita seg e qua: sequência 2 numa quinta)."
      },
      {
        "id": "CA2",
        "descricao": "Hoje ainda pendente não zera a sequência; ontem devido e não feito zera."
      },
      {
        "id": "CA3",
        "descricao": "A % considera só os dias devidos desde a criação dentro dos últimos 30 dias, com hoje contando só se feito; sem nenhum dia devido, a % vem nula."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/tasks/TaskStatsTest.java",
        "cenario": "Regra seg/qua/sex, feita em 05/10 (seg) e 07/10 (qua), hoje 08/10 (qui) → sequência 2."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/tasks/TaskStatsTest.java",
        "cenario": "Todos os dias, feita de 01 a 07/10, hoje 08/10 pendente → 7; com 07/10 sem marcação → 0."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/tasks/TaskStatsIT.java",
        "cenario": "Tarefa criada há 10 dias, todos os dias, feita em 5 dos 10 dias anteriores e hoje pendente → 50.00; criada hoje e pendente → null."
      }
    ]
  },
  {
    "id": "T03",
    "etapa": "6-tarefas",
    "titulo": "Tela Hoje: seção de tarefas do dia",
    "acao": "Criar TasksService no Angular e a seção 'Tarefas do dia' na TodayPage, logo depois de Compromissos: checklist das tarefas devidas hoje (emoji + título) na ordem definida, as feitas vão para o fim riscadas, progresso 'N/M feitas' com barra e 'Tudo feito hoje 🎉' quando completo; marcar/desmarcar com atualização otimista que volta se a API falhar; atalho para a tela Tarefas.",
    "story": "Como Pedro, quero marcar meus hábitos do dia direto na tela Hoje.",
    "arquivos": [
      "frontend/src/app/features/tasks/data/tasks.service.ts",
      "frontend/src/app/features/tasks/data/task.model.ts",
      "frontend/src/app/features/today/sections/today-tasks.component.ts"
    ],
    "dependencias": [
      "T01",
      "C10"
    ],
    "conceito_angular": "Atualização otimista com signals: o computed() de progresso e a ordem (feitas no fim) derivam de um linkedSignal da lista, que muda na hora do clique e é restaurado se a chamada falhar.",
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Marcar uma tarefa atualiza o progresso e a move para o fim riscada sem esperar a API; se a API falhar, volta ao estado anterior com aviso."
      },
      {
        "id": "CA2",
        "descricao": "Com todas feitas aparece 'Tudo feito hoje 🎉'; sem tarefas para hoje aparece um convite para criar a primeira."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/today/sections/today-tasks.component.spec.ts",
        "cenario": "Dado 'Ler' e 'Água' pendentes, quando marca 'Ler', então mostra '1/2 feitas' e 'Ler' é o último item antes do PUT responder; com PUT 500, volta a '0/2' e mostra erro."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/today/sections/today-tasks.component.spec.ts",
        "cenario": "Dado 2 tarefas feitas, então aparece 'Tudo feito hoje 🎉'; dado lista vazia, aparece o link para criar tarefa."
      }
    ]
  },
  {
    "id": "T04",
    "etapa": "6-tarefas",
    "titulo": "Tela Tarefas: cadastro, ordem, arquivo e histórico",
    "acao": "Criar a rota /tarefas no menu com a lista de tarefas ativas (arrastar para reordenar, com PUT /api/tasks/order), formulário em diálogo (título, emoji, dias da semana com 'todos os dias' marcado por padrão, horário de lembrete opcional), arquivar/desarquivar e excluir com confirmação, e por tarefa a sequência 🔥 e a % dos últimos 30 dias vindas de /api/tasks/stats; seção de arquivadas recolhida.",
    "story": "Como Pedro, quero organizar meus hábitos e acompanhar se estou mantendo cada um.",
    "arquivos": [
      "frontend/src/app/features/tasks/tasks.page.ts",
      "frontend/src/app/features/tasks/task-form.dialog.ts",
      "frontend/src/app/app.routes.ts",
      "frontend/src/app/layout/shell/shell.component.ts"
    ],
    "dependencias": [
      "T02",
      "T03"
    ],
    "conceito_angular": "Controle de formulário composto: os dias da semana são um FormControl<WeekDay[]> editado por um grupo de toggles (mat-button-toggle-group múltiplo), com validação de 'pelo menos um dia'.",
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Nova tarefa vem com todos os dias marcados; desmarcar todos bloqueia o salvar; o corpo enviado traz os dias escolhidos."
      },
      {
        "id": "CA2",
        "descricao": "Arrastar reordena na hora e chama PUT /order com a nova ordem; se falhar, volta à ordem anterior."
      },
      {
        "id": "CA3",
        "descricao": "Cada tarefa mostra a sequência e a % da API; excluir pede confirmação antes do DELETE."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/tasks/task-form.dialog.spec.ts",
        "cenario": "Diálogo novo abre com os 7 dias; ao deixar só SEG/QUA/SEX, POST com weekDays ['MON','WED','FRI']; sem nenhum dia, não chama a API."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/tasks/tasks.page.spec.ts",
        "cenario": "Arrastar a 3ª para o topo → PUT /api/tasks/order com os ids na nova ordem; com erro, a lista volta."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/tasks.spec.ts",
        "cenario": "Pelo menu Tarefas, cria 'Ler 20 min 📚', vê '🔥 0' e, depois de marcar na tela Hoje, volta e vê '🔥 1'; excluir pede confirmação."
      }
    ]
  },
  {
    "id": "T05",
    "etapa": "6-tarefas",
    "titulo": "Lembrete das tarefas e tarefas no resumo diário",
    "acao": "Adicionar horário de lembrete opcional em daily_tasks (V26); o dispatcher do cron avisa pelos canais padrão das Configurações quando o horário cai na janela e a tarefa, devida hoje, ainda não foi feita (uma vez por tarefa e dia); o resumo diário passa a contar 'N tarefas' do dia.",
    "story": "Como Pedro, quero ser lembrado do hábito que ainda não fiz e ver minhas tarefas no resumo da manhã.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V26__daily_task_reminders.sql",
      "backend/src/main/java/com/porganization/tasks/TaskReminderDispatcher.java",
      "backend/src/main/java/com/porganization/notifications/DailyDigestService.java",
      "backend/src/main/java/com/porganization/notifications/InternalCronController.java"
    ],
    "dependencias": [
      "T01",
      "I05"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Tarefa com lembrete às 15:00, devida hoje e não feita, é avisada por uma chamada de cron entre 15:00 e 15:10, uma vez só, pelos canais das Configurações."
      },
      {
        "id": "CA2",
        "descricao": "Tarefa já feita, arquivada ou não devida hoje não é avisada."
      },
      {
        "id": "CA3",
        "descricao": "O resumo diário inclui 'N tarefas' devidas hoje (ex.: 'Seu dia: 2 compromissos, 3 revisões, 1 vencimento, 4 tarefas')."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/tasks/TaskReminderIT.java",
        "cenario": "Clock 15:04 em São Paulo, 'Beber água' com lembrete 15:00 e canal PUSH → 1 envio com assunto 'Lembrete: Beber água'; cron de novo às 15:08 → continua 1."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/tasks/TaskReminderIT.java",
        "cenario": "Mesma tarefa marcada como feita hoje, ou arquivada, ou academia seg/qua/sex numa terça → 0 envios."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "unitario",
        "arquivo": "backend/src/test/java/com/porganization/notifications/DailyDigestServiceTest.java",
        "cenario": "TodayResponse com 2 compromissos, 3 revisões, 1 vencimento e 4 tarefas pendentes → assunto termina em '4 tarefas'."
      }
    ]
  },
  {
    "id": "T06",
    "etapa": "6-tarefas",
    "titulo": "Emojis pré-definidos nas tarefas",
    "acao": "Trocar o campo de texto do emoji por uma grade de emojis pré-definidos (hábitos comuns: água, leitura, academia, meditação, remédio...) escolhidos com um clique, com a opção 'sem emoji'. Tarefa antiga com emoji fora da lista mostra o dela como 'Emoji atual'.",
    "story": "Como Pedro, quero escolher o emoji da tarefa com um clique, sem precisar digitar.",
    "arquivos": [
      "frontend/src/app/features/tasks/task-form.dialog.ts"
    ],
    "dependencias": [
      "T04"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "O formulário mostra os emojis pré-definidos como botões de opção (radio), com 'sem emoji' marcado numa tarefa nova; clicar marca um e ele vai no POST (sem emoji = null)."
      },
      {
        "id": "CA2",
        "descricao": "Editar tarefa cujo emoji não está na lista mostra o emoji dela marcado como 'Emoji atual'."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/tasks/task-form.dialog.spec.ts",
        "cenario": "Nova tarefa: 'Sem emoji' marcado; clicar 'Leitura' marca 📚 e o POST leva emoji '📚'."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/tasks/task-form.dialog.spec.ts",
        "cenario": "Editando 'Surfar 🏄' → opção 'Emoji atual' com 🏄 marcada."
      },
      {
        "id": "T3",
        "criterio": "CA1",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/tasks.spec.ts",
        "cenario": "Criar 'Ler 20 min' escolhendo o emoji 'Leitura' pelo clique."
      }
    ]
  },
  {
    "id": "T07",
    "etapa": "6-tarefas",
    "titulo": "Cronômetro opcional para concluir a tarefa",
    "acao": "Campo opcional 'Cronômetro (minutos)' (1 a 240) na tarefa (coluna daily_tasks.timer_minutes, V28), devolvido no cadastro e em /api/tasks/day. Na tela Hoje, a tarefa com cronômetro ganha iniciar/pausar/retomar/cancelar; o tempo continua ao trocar de tela ou recarregar (TaskTimerService + localStorage) e, ao zerar, a tarefa é marcada como feita no dia em que o cronômetro começou. Marcar na mão cancela o cronômetro.",
    "story": "Como Pedro, quero ligar um cronômetro numa tarefa (ex.: meditar 10 min) e que ela se conclua sozinha quando o tempo acabar.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V28__daily_task_timer.sql",
      "backend/src/main/java/com/porganization/tasks/DailyTask.java",
      "backend/src/main/java/com/porganization/tasks/DailyTaskDtos.java",
      "backend/src/main/java/com/porganization/tasks/DailyTaskService.java",
      "frontend/src/app/features/tasks/data/task-timer.service.ts",
      "frontend/src/app/features/tasks/task-form.dialog.ts",
      "frontend/src/app/features/tasks/tasks.page.ts",
      "frontend/src/app/features/today/sections/today-tasks.component.ts"
    ],
    "dependencias": [
      "T03"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "A tarefa aceita timerMinutes de 1 a 240 (fora disso, 400); vazio = sem cronômetro. O valor volta no cadastro e no dia."
      },
      {
        "id": "CA2",
        "descricao": "Na tela Hoje, o cronômetro conta, pausa e retoma; ao zerar, chama PUT /completions do dia e a tarefa aparece feita, com aviso. Marcar na mão cancela o cronômetro."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/tasks/DailyTaskControllerIT.java",
        "cenario": "Criar 'Ler' com 20 min → /day traz timerMinutes 20; editar sem o campo zera; 0 e 241 → 400."
      },
      {
        "id": "T2",
        "criterio": "CA1",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/tasks/task-form.dialog.spec.ts",
        "cenario": "300 min não salva; 20 min vai no POST."
      },
      {
        "id": "T3",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/today/sections/today-tasks.component.spec.ts",
        "cenario": "1 min: 01:00 → 00:40 após 20 s; pausado não anda; ao zerar faz o PUT e mostra 1/2 feitas. Marcar na mão limpa o cronômetro."
      },
      {
        "id": "T4",
        "criterio": "CA2",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/tasks.spec.ts",
        "cenario": "Criar 'Meditar' com 1 min, iniciar na tela Hoje e, ao fim do tempo, ver '1/1 feitas'."
      }
    ]
  }
]
```

### Etapa 7: Design (Intelly Design System)

O visual do app segue o Intelly Design System (frontend/src/design-system/DESIGN_SYSTEM.md): cores só por token, raios do design system, sem sombras, botões em pílula. O tema do Angular Material é apontado para os tokens, então componentes novos já nascem no padrão.

```json
[
  {
    "id": "U01",
    "etapa": "7-design",
    "titulo": "Visual Intelly: tema, tela Hoje, agenda semanal, gráficos e tema escuro",
    "acao": "Trazer o Intelly Design System para frontend/src/design-system (tokens.css, components.css, DESIGN_SYSTEM.md); apontar as variáveis --mat-sys-* do Angular Material para os tokens (cores, raios, títulos em peso 600, sem sombras) e trocar a fonte para Manrope; menu lateral escuro e arredondado como a .ds-sidenav; cards de métrica do Resumo de finanças com as superfícies lavender/ink/steel/slate e as formas decorativas; saudação pelo horário na tela Hoje. Tokens extras para o que o design system não cobre: --status-positive e --status-negative. Tela Hoje no layout do painel do Intelly: cards de métrica no topo (compromissos, revisões, gasto de hoje, previsto), seções em cards e coluna da direita com mini calendário e linha do tempo do dia. Aba Semana de Compromissos com o dia em pílula (hoje em ink) e cada ocorrência num card (lavender com horário, steel o dia todo). Gráficos do Resumo com cores e fonte dos tokens, redesenhados ao trocar o tema. Tema escuro do design system com a escolha Claro/Escuro/Sistema em Configurações > Aparência, guardada no aparelho.",
    "story": "Como Pedro, quero o app com a cara do meu design system, sem perder nada do que já funciona.",
    "arquivos": [
      "frontend/src/styles.scss",
      "frontend/src/design-system/tokens.css",
      "frontend/src/app/layout/shell/shell.component.scss",
      "frontend/src/app/features/finance/dashboard/finance-dashboard.page.html",
      "frontend/src/app/features/today/today.page.ts",
      "frontend/src/app/features/today/sections/today-agenda.component.ts",
      "frontend/src/app/features/commitments/views/week-view.component.ts",
      "frontend/src/app/features/finance/dashboard/charts/chart-theme.ts",
      "frontend/src/app/core/theme/theme.service.ts",
      "frontend/src/app/features/settings/appearance.component.ts"
    ],
    "dependencias": [],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "Botões, campos, diálogos, abas e listas usam as cores, os raios e a fonte do design system, sem sombras, sem CSS por tela."
      },
      {
        "id": "CA2",
        "descricao": "Cada seção continua com um h1 com o nome dela e o item do menu atual destacado (contrato do B09)."
      },
      {
        "id": "CA3",
        "descricao": "Nos cards de métrica o valor fica numa linha e nunca sobre a forma decorativa; valores negativos são indicados pelo sinal, não pela cor, sobre steel, slate e ink."
      },
      {
        "id": "CA4",
        "descricao": "Escolher 'Escuro' em Configurações > Aparência troca o app na hora (tokens do tema escuro do design system, gráficos inclusive) e a escolha continua ao reabrir neste aparelho."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA2",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/navigation.spec.ts",
        "cenario": "Cada item do menu leva à seção com h1 do nome e aria-current no item."
      },
      {
        "id": "T2",
        "criterio": "CA1",
        "tipo": "unitario",
        "arquivo": "frontend/src/app/features/today/today.page.spec.ts",
        "cenario": "saudacaoPara: 5h e 11h → 'Bom dia'; 12h e 17h → 'Boa tarde'; 18h e 2h → 'Boa noite'."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/finance-dashboard.spec.ts",
        "cenario": "O Resumo mostra 'R$ 4.550,00' e desenha os gráficos sem erro no console com o tema novo."
      },
      {
        "id": "T4",
        "criterio": "CA4",
        "tipo": "unitario",
        "arquivo": "frontend/src/app/core/theme/theme.service.spec.ts",
        "cenario": "Começa claro com data-theme='light'; set('dark') grava data-theme='dark' e o localStorage; com 'dark' guardado, abre escuro."
      }
    ]
  }
]
```

### Etapa 8: Estatísticas

Uma tela que junta os números de tarefas, estudos e finanças. Os dados já existem nas outras APIs; só o histórico diário das tarefas é novo.

```json
[
  {
    "id": "S01",
    "etapa": "8-estatisticas",
    "titulo": "Tela Estatísticas",
    "acao": "Item 'Estatísticas' no menu (/estatisticas) que junta o que estava espalhado, num período de 7, 30 ou 90 dias: cards de % das tarefas feitas, maior sequência, tempo de estudo e revisões; mapa de calor das tarefas por dia (colunas de segunda a domingo) e sequência/% de cada tarefa; minutos de estudo por semana e por matéria; entradas, saídas e saldo do mês. Endpoint novo GET /api/tasks/history?from&to (máx. 366 dias, futuro de fora) com devidas x feitas por dia, contando as tarefas ativas.",
    "story": "Como Pedro, quero uma tela que mostre o meu progresso em tarefas, estudos e dinheiro num lugar só.",
    "arquivos": [
      "backend/src/main/java/com/porganization/tasks/DailyTaskService.java",
      "backend/src/main/java/com/porganization/tasks/DailyTaskController.java",
      "backend/src/main/java/com/porganization/tasks/DailyTaskDtos.java",
      "frontend/src/app/features/stats/stats.page.ts",
      "frontend/src/app/features/stats/stats.page.html",
      "frontend/src/app/features/stats/stats.page.scss",
      "frontend/src/app/app.routes.ts",
      "frontend/src/app/layout/shell/shell.component.ts"
    ],
    "dependencias": [
      "T02",
      "E08",
      "F11"
    ],
    "status": "concluida",
    "criterios_de_aceite": [
      {
        "id": "CA1",
        "descricao": "GET /api/tasks/history devolve, por dia de from até hoje (dias futuros de fora), quantas tarefas ativas eram devidas e quantas foram feitas; intervalo acima de 366 dias → 400."
      },
      {
        "id": "CA2",
        "descricao": "A tela Estatísticas mostra, no período escolhido (padrão 30 dias), a % de tarefas feitas, a maior sequência, o tempo de estudo, as revisões, o mapa de calor, os minutos por matéria (só com estudo) e o resumo do mês; trocar o período busca de novo tarefas e estudos."
      },
      {
        "id": "CA3",
        "descricao": "O item Estatísticas está no menu e abre a tela com h1 'Estatísticas'."
      }
    ],
    "testes_dos_criterios": [
      {
        "id": "T1",
        "criterio": "CA1",
        "tipo": "integracao",
        "arquivo": "backend/src/test/java/com/porganization/tasks/DailyTaskControllerIT.java",
        "cenario": "Água todo dia + Academia seg/qua: seg 2 devidas/1 feita, ter 1/0, qua 2/1; quinta em diante fora; 2025-01-01 a hoje → 400."
      },
      {
        "id": "T2",
        "criterio": "CA2",
        "tipo": "componente",
        "arquivo": "frontend/src/app/features/stats/stats.page.spec.ts",
        "cenario": "3 de 4 devidas → 75%; maior sequência 🔥 5; 95 min → 1h35; matéria sem minutos fora; saldo 600,00; trocar para 7 dias busca from = hoje-6."
      },
      {
        "id": "T3",
        "criterio": "CA3",
        "tipo": "e2e",
        "arquivo": "frontend/e2e/navigation.spec.ts",
        "cenario": "Menu > Estatísticas leva a /estatisticas com h1 'Estatísticas'."
      }
    ]
  }
]
```

### Etapa 9: Migração para a VPS (login próprio, API e banco na Hostinger)

A API e o banco saem do Render e do Supabase para a VPS da Hostinger (KVM 1: 1 vCPU, 4 GB, compartilhada com o Lynx PDV, que já usa o Traefik dela). O login sai do Supabase Auth e passa a ser da própria API. O frontend continua na Vercel. A pesquisa que embasa as decisões está no relatório do Gemini (dez/2026); as decisões estão abaixo.

| Decisão | Por quê |
|---|---|
| Login na própria API: `/api/auth/*`, senha com bcrypt, access token JWT ES256 de 15 min assinado pela API, refresh token opaco de 30 dias com rotação | sem container nem dependência do Supabase |
| Refresh token no `localStorage`, não em cookie | o frontend (`*.vercel.app`) e a API (`lynxpdv.cloud`) são sites diferentes; cookie de terceiro é bloqueado pelos navegadores. É o mesmo lugar onde o `supabase-js` guarda a sessão hoje; a rotação com detecção de reuso limita o estrago de um token roubado |
| Endereço `https://porg-api.lynxpdv.cloud`, roteado pelo Traefik que já existe na VPS, só para `PathPrefix(/api)` | registro DNS sem custo; nada novo nas portas 80/443; `/internal/**` e `/actuator/**` ficam inacessíveis de fora |
| Compose próprio (`porg-api` + `porg-postgres` 17), sem `ports:` publicadas, com limites de memória (768 MB, 512 MB) | isola do Lynx PDV, que continua intocado |
| Jobs com `@Scheduled` dentro da API | na VPS a API não hiberna; o cron externo e o `CRON_SECRET` saem na virada |
| Banco novo e vazio criado pelo Flyway, sem migração de dados | o projeto do Supabase foi excluído (confirmado em 2026-12-07), então não há o que copiar: a conta é criada de novo pelo app depois da virada; o baseline na versão 0 deixa de ser necessário |
| RLS sem policies continua em toda tabela | não protege mais nada fora do Supabase, mas tirar exige mexer em todas as tabelas; fica para depois da virada |
| Backup diário `pg_dump` + `restic` para o Cloudflare R2, além do backup semanal da Hostinger | restaurar o snapshot da Hostinger volta a VPS inteira, inclusive o Lynx |

Ordem e paralelismo: V01, V07, V08, V09 e V10 não dependem umas das outras (a B11, deploy no Render e no Supabase, deixou de ser pré-requisito: o projeto do Supabase não responde mais e a etapa 9 substitui esse deploy); V02 e V03 rodam juntas depois da V01 (cada uma no seu controller); V04 depois da V02 (usa o envio de e-mail e os tokens de e-mail dela); V05 depois de V02 e V03; V11 depois de V02, V03, V09 e V10 (ensaia o stack inteiro); V06 depois de V04 e V05; V12 é a virada, por último. Uma spec só começa quando as dependências tiveram testes verdes, revisão aprovada e PR mergeado. V01 a V06 e V11 fazem merge na branch de integração `etapa-9-vps` (elas trocam o login e derrubariam a produção atual); V07 a V10 vão direto para a `main`; a V12 leva a `etapa-9-vps` para a `main`. Toda migração nova desta etapa fica na V33 (só a V01 cria tabela).

```json
[
  {
    "id": "V01",
    "etapa": "9-vps",
    "titulo": "Tabelas de login e JWT emitido pela própria API",
    "acao": "Criar a migração V33__auth.sql com app_users (id uuid, email único sem diferenciar maiúsculas, password_hash, email_confirmed_at, created_at, updated_at), refresh_tokens (id, user_id, family_id, token_hash único, expires_at, revoked_at, replaced_by, created_at) e email_tokens (id, user_id, purpose CONFIRM_EMAIL ou RESET_PASSWORD, token_hash único, expires_at, used_at, created_at), todas com RLS. Criar o JwtService (Nimbus, ES256) que assina o access token de 15 min com iss=AUTH_ISSUER, aud=authenticated, sub=id do usuário, email e kid, com a chave privada EC P-256 em JWK JSON na variável AUTH_JWT_PRIVATE_KEY; trocar o JwtDecoder do JWKS do Supabase por um decoder com a chave pública local, validando assinatura, alg ES256, iss, aud e exp; criar o bean BCryptPasswordEncoder; liberar /api/auth/** sem token no SecurityConfig. Tirar SUPABASE_JWKS_URI e SUPABASE_ISSUER de application.yml, .env.example e render.yaml, e fazer TestJwks/IntegrationTest usarem a mesma chave configurada.",
    "story": "Como Pedro, quero que a própria API emita e valide os tokens de login para não depender do Supabase Auth.",
    "arquivos": [
      "backend/src/main/resources/db/migration/V33__auth.sql",
      "backend/src/main/java/com/porganization/auth/AppUser.java",
      "backend/src/main/java/com/porganization/auth/AppUserRepository.java",
      "backend/src/main/java/com/porganization/auth/RefreshToken.java",
      "backend/src/main/java/com/porganization/auth/RefreshTokenRepository.java",
      "backend/src/main/java/com/porganization/auth/EmailToken.java",
      "backend/src/main/java/com/porganization/auth/EmailTokenRepository.java",
      "backend/src/main/java/com/porganization/auth/JwtService.java",
      "backend/src/main/java/com/porganization/auth/AuthKeyConfig.java",
      "backend/src/main/java/com/porganization/security/SecurityConfig.java",
      "backend/src/main/resources/application.yml",
      "backend/src/test/java/com/porganization/support/TestJwks.java",
      "backend/src/test/java/com/porganization/support/IntegrationTest.java",
      ".env.example",
      "render.yaml"
    ],
    "dependencias": ["B04"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "A V33 cria app_users, refresh_tokens e email_tokens com RLS ativo; dois usuários com 'Pedro@x.com' e 'pedro@x.com' não podem coexistir; apagar o usuário apaga os tokens dele." },
      { "id": "CA2", "descricao": "O token emitido pelo JwtService tem header alg ES256 com kid, e claims sub (UUID do usuário), email, iss = AUTH_ISSUER, aud = authenticated, iat e exp = iat + 15 min; GET /api/me com ele responde 200 com o mesmo userId." },
      { "id": "CA3", "descricao": "GET /api/me responde 401 para token assinado por outra chave, com iss diferente, com aud diferente, expirado, com alg HS256 ou com alg none." },
      { "id": "CA4", "descricao": "Sem AUTH_JWT_PRIVATE_KEY, ou com uma chave que não é EC P-256 privada, a aplicação não sobe e a mensagem de erro diz qual variável corrigir sem imprimir o valor dela." },
      { "id": "CA5", "descricao": "POST /api/auth/qualquer-coisa não exige token (não responde 401 por falta dele); /api/me sem token continua 401; nenhum arquivo do backend referencia SUPABASE_JWKS_URI ou SUPABASE_ISSUER." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSchemaIT.java", "cenario": "Dado o banco migrado, quando insere 'Pedro@x.com' e depois 'pedro@x.com', então o segundo falha por unicidade; apagar o usuário remove refresh_tokens e email_tokens dele; RowLevelSecurityTest continua verde com as tabelas novas." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/auth/JwtServiceTest.java", "cenario": "Dado um relógio fixo e uma chave EC de teste, quando emite o token do usuário U, então o header tem ES256 e kid, e as claims têm sub U, email, iss, aud authenticated e exp 15 min depois do iat." },
      { "id": "T3", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/security/MeControllerTest.java", "cenario": "Dado um token emitido pelo JwtService da aplicação, quando chama GET /api/me, então responde 200 com o userId do sub." },
      { "id": "T4", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/security/SecurityConfigTest.java", "cenario": "Para cada token inválido (outra chave, iss errado, aud errado, expirado, HS256, none), GET /api/me responde 401." },
      { "id": "T5", "criterio": "CA4", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/auth/AuthKeyConfigTest.java", "cenario": "Com ApplicationContextRunner: sem a variável, o contexto falha citando AUTH_JWT_PRIVATE_KEY; com uma chave RSA ou só a parte pública, falha; a mensagem não contém o JSON da chave." },
      { "id": "T6", "criterio": "CA5", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/security/SecurityConfigTest.java", "cenario": "POST /api/auth/inexistente sem token responde 404 (não 401); GET /api/me sem token responde 401; uma busca por SUPABASE_ em backend/src/main não encontra nada." }
    ]
  },
  {
    "id": "V02",
    "etapa": "9-vps",
    "titulo": "Cadastro e confirmação de e-mail",
    "acao": "Criar AuthSignupController com POST /api/auth/signup {email, password}, POST /api/auth/confirm {token} e POST /api/auth/resend-confirmation {email}. O cadastro valida o e-mail e a senha (mínimo 8 caracteres, com letra e número), grava o hash bcrypt, cria um email_token CONFIRM_EMAIL (32 bytes aleatórios em base64url, só o SHA-256 no banco, validade de 24 h) e envia o e-mail (template Thymeleaf) com o link ${APP_URL}/confirmar-email?token=.... Para não revelar quem tem conta, o cadastro e o reenvio respondem sempre 202 com o mesmo corpo; se o e-mail já existe, a pessoa recebe um e-mail avisando que já tem conta. Com porganization.auth.require-email-confirmation=false (perfil dev, sem SMTP), a conta já nasce confirmada.",
    "story": "Como Pedro, quero criar a conta e confirmar o e-mail pela própria API, sem o Supabase.",
    "arquivos": [
      "backend/src/main/java/com/porganization/auth/AuthSignupController.java",
      "backend/src/main/java/com/porganization/auth/SignupService.java",
      "backend/src/main/java/com/porganization/auth/EmailTokenService.java",
      "backend/src/main/java/com/porganization/auth/AuthMailer.java",
      "backend/src/main/resources/templates/email/confirmar-email.html",
      "backend/src/main/resources/templates/email/conta-existente.html",
      "backend/src/main/resources/application.yml",
      "backend/src/main/resources/application-dev.yml"
    ],
    "dependencias": ["V01"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "POST /api/auth/signup com e-mail novo e senha válida responde 202, cria o usuário com email_confirmed_at nulo e senha em bcrypt (nunca em texto), e envia um e-mail com link para /confirmar-email?token=." },
      { "id": "CA2", "descricao": "Com e-mail já cadastrado, a resposta é idêntica (202, mesmo corpo), nenhum usuário novo é criado e o e-mail enviado avisa que a conta já existe." },
      { "id": "CA3", "descricao": "E-mail inválido ou senha fraca (menos de 8 caracteres, sem letra ou sem número) responde 400 ProblemDetail em português indicando o campo." },
      { "id": "CA4", "descricao": "POST /api/auth/confirm com o token do link responde 204 e preenche email_confirmed_at; o mesmo token de novo, um token expirado ou inventado responde 400 'Link inválido ou expirado.'." },
      { "id": "CA5", "descricao": "O banco guarda só o SHA-256 do token de confirmação; o token em claro não aparece no banco nem nos logs." },
      { "id": "CA6", "descricao": "Com require-email-confirmation=false, o cadastro cria o usuário já confirmado e não envia e-mail." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSignupControllerIT.java", "cenario": "Com GreenMail: signup de novo@x.com com 'senha1234' → 202; app_users tem a linha com hash começando em $2 e email_confirmed_at nulo; o GreenMail recebeu 1 e-mail com link contendo /confirmar-email?token=." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSignupControllerIT.java", "cenario": "Dado pedro@x.com cadastrado, signup de PEDRO@x.com → 202 com corpo igual ao de um cadastro novo; continua 1 usuário; o e-mail recebido fala que a conta já existe e não tem link de confirmação." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSignupControllerIT.java", "cenario": "Senhas 'abc12', 'abcdefgh', '12345678' e e-mail 'nao-e-email' → 400 com o campo no ProblemDetail." },
      { "id": "T4", "criterio": "CA4", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSignupControllerIT.java", "cenario": "Token do e-mail → 204 e usuário confirmado; o mesmo token de novo → 400; token com relógio 25 h depois → 400; 'inventado' → 400." },
      { "id": "T5", "criterio": "CA5", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSignupControllerIT.java", "cenario": "Com OutputCaptureExtension: o token do link não aparece no log; email_tokens.token_hash é o SHA-256 dele e nenhuma coluna contém o token em claro." },
      { "id": "T6", "criterio": "CA6", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSignupNoConfirmationIT.java", "cenario": "Com a propriedade false: signup → 202, usuário com email_confirmed_at preenchido, GreenMail sem mensagens." }
    ]
  },
  {
    "id": "V03",
    "etapa": "9-vps",
    "titulo": "Login, renovação e logout",
    "acao": "Criar AuthSessionController com POST /api/auth/login {email, password} → 200 {accessToken, expiresIn: 900, refreshToken, user {id, email}}, POST /api/auth/refresh {refreshToken} → novo par e POST /api/auth/logout {refreshToken} → 204. O refresh token é opaco (32 bytes aleatórios), vale 30 dias e só o SHA-256 fica no banco; cada renovação revoga o token usado (replaced_by) e emite outro da mesma família; reusar um token já revogado revoga a família inteira. Credencial errada e e-mail inexistente dão a mesma resposta 401 code invalid_credentials (com bcrypt contra um hash fictício para o tempo não denunciar); e-mail não confirmado dá 403 code email_not_confirmed. Limitar tentativas em memória: 5 falhas por e-mail ou 20 por IP em 15 min → 429 code too_many_attempts com Retry-After.",
    "story": "Como Pedro, quero entrar, continuar logado e sair usando a própria API.",
    "arquivos": [
      "backend/src/main/java/com/porganization/auth/AuthSessionController.java",
      "backend/src/main/java/com/porganization/auth/SessionService.java",
      "backend/src/main/java/com/porganization/auth/RefreshTokenService.java",
      "backend/src/main/java/com/porganization/auth/LoginAttemptLimiter.java",
      "backend/src/main/java/com/porganization/common/GlobalExceptionHandler.java"
    ],
    "dependencias": ["V01"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Login com e-mail (sem diferenciar maiúsculas) e senha corretos de usuário confirmado responde 200 com accessToken aceito por GET /api/me, expiresIn 900, refreshToken e user {id, email}." },
      { "id": "CA2", "descricao": "Senha errada e e-mail inexistente respondem o mesmo 401 code invalid_credentials; usuário não confirmado com senha certa responde 403 code email_not_confirmed." },
      { "id": "CA3", "descricao": "POST /api/auth/refresh com refresh token válido devolve um par novo e revoga o usado; refresh expirado ou inventado responde 401." },
      { "id": "CA4", "descricao": "Reusar um refresh token já trocado responde 401 e revoga a família inteira: o token mais novo daquela família também deixa de funcionar; outras sessões do mesmo usuário continuam." },
      { "id": "CA5", "descricao": "POST /api/auth/logout responde 204 e o refresh token daquela sessão (e os da família) deixam de renovar." },
      { "id": "CA6", "descricao": "A 6ª falha seguida para o mesmo e-mail em 15 min responde 429 code too_many_attempts com Retry-After, mesmo com a senha certa; passados 15 min, volta a aceitar." },
      { "id": "CA7", "descricao": "A senha e os tokens não aparecem em nenhum log, nem em erro de validação." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSessionControllerIT.java", "cenario": "Dado pedro@x.com confirmado com 'senha1234', login com 'Pedro@X.com' → 200; GET /api/me com o accessToken → 200 com o id dele." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSessionControllerIT.java", "cenario": "Senha errada e ninguem@x.com → 401 com o mesmo corpo; usuário sem confirmação → 403 email_not_confirmed." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSessionControllerIT.java", "cenario": "refresh(R1) → R2; refresh com token de 31 dias atrás (relógio de teste) → 401; 'inventado' → 401." },
      { "id": "T4", "criterio": "CA4", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSessionControllerIT.java", "cenario": "Duas sessões A e B; em A, refresh(R1) → R2, depois refresh(R1) de novo → 401; refresh(R2) → 401; refresh do token da sessão B → 200." },
      { "id": "T5", "criterio": "CA5", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSessionControllerIT.java", "cenario": "logout(R1) → 204; refresh(R1) → 401." },
      { "id": "T6", "criterio": "CA6", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/auth/LoginAttemptLimiterTest.java", "cenario": "Com relógio controlado: 5 falhas para o e-mail → a 6ª tentativa é bloqueada com retryAfter > 0; 21 tentativas de e-mails diferentes do mesmo IP → bloqueado; avançando 15 min, libera." },
      { "id": "T7", "criterio": "CA6", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSessionControllerIT.java", "cenario": "5 logins com senha errada e o 6º com a certa → 429 too_many_attempts com header Retry-After." },
      { "id": "T8", "criterio": "CA7", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/AuthSessionControllerIT.java", "cenario": "Com OutputCaptureExtension, após login, login errado, refresh e logout, a saída não contém 'senha1234' nem nenhum dos tokens emitidos." }
    ]
  },
  {
    "id": "V04",
    "etapa": "9-vps",
    "titulo": "Esqueci a senha",
    "acao": "Criar PasswordResetController com POST /api/auth/forgot {email} e POST /api/auth/reset {token, password}. O forgot responde sempre 202; se o usuário existe, invalida os pedidos anteriores, cria um email_token RESET_PASSWORD de 1 h e envia o link ${APP_URL}/redefinir-senha?token=...; no máximo 3 e-mails por endereço por hora (acima disso ainda responde 202, sem enviar). O reset valida a senha com a mesma regra do cadastro, grava o novo hash, marca o token como usado, confirma o e-mail se ainda não estava e revoga todos os refresh tokens do usuário.",
    "story": "Como Pedro, quero redefinir a senha pelo e-mail se eu esquecer.",
    "arquivos": [
      "backend/src/main/java/com/porganization/auth/PasswordResetController.java",
      "backend/src/main/java/com/porganization/auth/PasswordResetService.java",
      "backend/src/main/resources/templates/email/redefinir-senha.html"
    ],
    "dependencias": ["V01", "V02"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "POST /api/auth/forgot responde 202 com o mesmo corpo para e-mail cadastrado e não cadastrado; só o cadastrado recebe e-mail, com link para /redefinir-senha?token=." },
      { "id": "CA2", "descricao": "POST /api/auth/reset com token válido e senha forte responde 204; o login com a senha nova funciona e com a antiga dá 401." },
      { "id": "CA3", "descricao": "Depois do reset, os refresh tokens anteriores do usuário deixam de renovar e o e-mail fica confirmado." },
      { "id": "CA4", "descricao": "Token usado, expirado (mais de 1 h), inventado ou de um pedido anterior ao último responde 400 'Link inválido ou expirado.'; senha fraca responde 400 indicando o campo." },
      { "id": "CA5", "descricao": "O 4º pedido de forgot para o mesmo e-mail na mesma hora responde 202 mas não envia e-mail." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/PasswordResetControllerIT.java", "cenario": "Com GreenMail: forgot de pedro@x.com e de ninguem@x.com → ambos 202 com corpo igual; 1 e-mail só, para pedro, com /redefinir-senha?token=." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/PasswordResetControllerIT.java", "cenario": "reset com o token do e-mail e 'novaSenha99' → 204; login com 'novaSenha99' → 200; com 'senha1234' → 401." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/PasswordResetControllerIT.java", "cenario": "Dado um refresh token emitido antes, depois do reset refresh → 401; usuário que não estava confirmado fica com email_confirmed_at preenchido." },
      { "id": "T4", "criterio": "CA4", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/PasswordResetControllerIT.java", "cenario": "Token já usado, token com relógio 61 min depois, 'inventado' e o token do 1º de dois pedidos → 400; senha 'curta1' → 400 com o campo." },
      { "id": "T5", "criterio": "CA5", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/auth/PasswordResetControllerIT.java", "cenario": "4 forgots seguidos para pedro@x.com → todos 202; o GreenMail tem 3 e-mails." }
    ]
  },
  {
    "id": "V05",
    "etapa": "9-vps",
    "titulo": "Frontend sem supabase-js: sessão pela API",
    "acao": "Reescrever o AuthService sobre o HttpClient chamando /api/auth/login, /signup, /refresh e /logout, guardando {accessToken, expiresAt, refreshToken, user} em localStorage['porg-session']. O freshAccessToken renova quando faltam menos de 60 s para expirar, com uma única renovação em andamento compartilhada entre requisições simultâneas; falha na renovação encerra a sessão. O authInterceptor não põe token nem trata 401 nas rotas /api/auth/* (marcadas com HttpContextToken). Traduzir os códigos de erro da API (invalid_credentials, email_not_confirmed, too_many_attempts e validação) para as mensagens em português. Remover @supabase/supabase-js, supabase.client.ts e supabaseUrl/supabaseKey dos environments, e fazer e2e/support/session.ts plantar a sessão nova.",
    "story": "Como Pedro, quero que o app entre e continue logado usando a nossa API, sem o Supabase.",
    "arquivos": [
      "frontend/src/app/core/auth/auth.service.ts",
      "frontend/src/app/core/auth/auth.interceptor.ts",
      "frontend/src/app/core/auth/auth-api.ts",
      "frontend/src/app/core/auth/supabase.client.ts",
      "frontend/src/environments/environment.ts",
      "frontend/src/environments/environment.development.ts",
      "frontend/src/app/features/auth/signup/signup.component.ts",
      "frontend/e2e/support/session.ts",
      "frontend/package.json"
    ],
    "dependencias": ["V02", "V03"],
    "conceito_angular": "HttpContextToken: um valor que viaja junto com a requisição e que o interceptor lê, aqui usado para marcar as chamadas de login que não devem receber o Bearer nem derrubar a sessão num 401.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "signIn chama POST /api/auth/login, salva a sessão em localStorage['porg-session'] e isAuthenticated() vira true; ao recarregar o app, a sessão salva é lida antes do guard decidir." },
      { "id": "CA2", "descricao": "Com o token a menos de 60 s de expirar, uma requisição à API renova antes e usa o token novo; três requisições simultâneas geram uma única chamada a /api/auth/refresh." },
      { "id": "CA3", "descricao": "Se a renovação falha (401), a sessão é apagada e o app vai para /login." },
      { "id": "CA4", "descricao": "Chamadas a /api/auth/* não recebem Authorization e um 401 delas não chama signOut; as demais chamadas à API recebem o Bearer como antes." },
      { "id": "CA5", "descricao": "invalid_credentials, email_not_confirmed e too_many_attempts aparecem para o usuário com as mensagens em português de hoje." },
      { "id": "CA6", "descricao": "signOut chama POST /api/auth/logout com o refresh token, apaga a sessão e vai para /login mesmo se a API estiver fora." },
      { "id": "CA7", "descricao": "O package.json não tem @supabase/supabase-js e nenhum arquivo em frontend/src referencia supabase; npm test e os e2e passam com a sessão plantada nova." },
      { "id": "CA8", "descricao": "Com duas abas abertas, a aba que precisa renovar primeiro relê localStorage['porg-session'] e usa a sessão que outra aba já renovou; só uma aba por vez chama /api/auth/refresh, e a sessão salva por uma aba vale nas outras (evento storage). Duas abas renovando ao mesmo tempo não derrubam a sessão (a API revoga a família quando o mesmo refresh token é usado duas vezes)." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/core/auth/auth.service.spec.ts", "cenario": "Com HttpTestingController: signIn responde 200 → localStorage tem porg-session e isAuthenticated() é true; um AuthService novo com a sessão já salva resolve ready com o usuário." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/core/auth/auth.interceptor.spec.ts", "cenario": "Com vi.useFakeTimers e sessão expirando em 30 s: três GETs simultâneos → 1 POST /api/auth/refresh; respondido, os três saem com o token novo." },
      { "id": "T3", "criterio": "CA3", "tipo": "componente", "arquivo": "frontend/src/app/core/auth/auth.service.spec.ts", "cenario": "refresh responde 401 → porg-session removido, isAuthenticated() false e navegação para /login." },
      { "id": "T4", "criterio": "CA4", "tipo": "componente", "arquivo": "frontend/src/app/core/auth/auth.interceptor.spec.ts", "cenario": "POST /api/auth/login sai sem Authorization e o 401 dele não chama signOut; GET /api/me sai com Bearer." },
      { "id": "T5", "criterio": "CA5", "tipo": "componente", "arquivo": "frontend/src/app/core/auth/auth.service.spec.ts", "cenario": "Respostas com code invalid_credentials, email_not_confirmed e too_many_attempts → signIn rejeita com 'E-mail ou senha incorretos.', 'Confirme seu e-mail...' e 'Muitas tentativas...'." },
      { "id": "T6", "criterio": "CA6", "tipo": "componente", "arquivo": "frontend/src/app/core/auth/auth.service.spec.ts", "cenario": "signOut com a API respondendo erro de rede → sessão apagada e navegação para /login; com a API ok → POST /api/auth/logout levou o refreshToken." },
      { "id": "T7", "criterio": "CA7", "tipo": "e2e", "arquivo": "frontend/e2e/navigation.spec.ts", "cenario": "Com entrarComSessaoFalsa plantando porg-session, o app abre em /hoje logado; uma busca por 'supabase' em frontend/src e frontend/package.json não encontra nada." },
      { "id": "T8", "criterio": "CA8", "tipo": "componente", "arquivo": "frontend/src/app/core/auth/auth.service.spec.ts", "cenario": "Dado sessão quase expirada em memória e localStorage já com um par mais novo (gravado por outra aba), quando freshAccessToken roda, então usa o token do localStorage sem chamar /api/auth/refresh; e dado navigator.locks disponível, então a renovação roda dentro de navigator.locks.request('porg-refresh') e relê o localStorage já dentro do lock (sem a API de locks, cai na renovação única por aba); e dado um evento storage com sessão nova, então isAuthenticated e o próximo Bearer usam a sessão nova; e dado logout em outra aba (porg-session removida), então esta aba encerra a sessão." }
    ]
  },
  {
    "id": "V06",
    "etapa": "9-vps",
    "titulo": "Telas de confirmar e-mail, esqueci a senha e redefinir senha",
    "acao": "Criar as rotas públicas /confirmar-email (lê ?token=, chama POST /api/auth/confirm e mostra sucesso com botão para entrar, ou erro com opção de reenviar o e-mail), /esqueci-senha (formulário de e-mail → POST /api/auth/forgot e sempre a mesma mensagem de 'se houver conta, enviamos um link') e /redefinir-senha (lê ?token=, pede a senha nova duas vezes com a mesma regra do cadastro e chama POST /api/auth/reset; no sucesso vai para /login com aviso). Na tela de login, link 'Esqueci minha senha'; na de cadastro, depois de enviar, a mensagem de confirmar o e-mail com botão de reenviar.",
    "story": "Como Pedro, quero confirmar meu e-mail e recuperar a senha pelas telas do app.",
    "arquivos": [
      "frontend/src/app/features/auth/confirm-email/confirm-email.component.ts",
      "frontend/src/app/features/auth/forgot-password/forgot-password.component.ts",
      "frontend/src/app/features/auth/reset-password/reset-password.component.ts",
      "frontend/src/app/features/auth/login/login.component.html",
      "frontend/src/app/features/auth/signup/signup.component.ts",
      "frontend/src/app/core/auth/auth.service.ts",
      "frontend/src/app/app.routes.ts"
    ],
    "dependencias": ["V04", "V05"],
    "conceito_angular": "withComponentInputBinding: o parâmetro ?token= da URL chega direto num input() do componente, sem injetar ActivatedRoute.",
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "/confirmar-email?token=X chama POST /api/auth/confirm com X; 204 mostra 'E-mail confirmado' com botão para /login; 400 mostra 'Link inválido ou expirado' e um campo para reenviar a confirmação." },
      { "id": "CA2", "descricao": "/esqueci-senha envia o e-mail para POST /api/auth/forgot e mostra sempre 'Se houver uma conta com este e-mail, enviamos um link.'" },
      { "id": "CA3", "descricao": "/redefinir-senha?token=X só habilita o botão com as duas senhas iguais e fortes; 204 leva a /login com aviso 'Senha alterada'; 400 mostra o erro e link para pedir outro e-mail." },
      { "id": "CA4", "descricao": "As três rotas abrem sem estar logado; a tela de login tem o link 'Esqueci minha senha' para /esqueci-senha." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "componente", "arquivo": "frontend/src/app/features/auth/confirm-email/confirm-email.component.spec.ts", "cenario": "Com token 'abc': POST /api/auth/confirm {token:'abc'}; 204 → texto 'E-mail confirmado'; 400 → 'Link inválido ou expirado' e botão de reenviar." },
      { "id": "T2", "criterio": "CA2", "tipo": "componente", "arquivo": "frontend/src/app/features/auth/forgot-password/forgot-password.component.spec.ts", "cenario": "Envia pedro@x.com → POST /api/auth/forgot e a mensagem genérica aparece." },
      { "id": "T3", "criterio": "CA3", "tipo": "componente", "arquivo": "frontend/src/app/features/auth/reset-password/reset-password.component.spec.ts", "cenario": "Senhas diferentes ou 'curta1' → botão desabilitado; iguais e fortes → POST /api/auth/reset; 204 → navega para /login; 400 → mensagem de erro." },
      { "id": "T4", "criterio": "CA4", "tipo": "e2e", "arquivo": "frontend/e2e/auth.spec.ts", "cenario": "Sem sessão, /login tem o link 'Esqueci minha senha' que abre /esqueci-senha; /confirmar-email e /redefinir-senha abrem sem redirecionar para /login." }
    ]
  },
  {
    "id": "V07",
    "etapa": "9-vps",
    "titulo": "Jobs agendados dentro da API",
    "acao": "Criar o InternalJobsScheduler, ligado só com porganization.jobs.internal-dispatch=true (falso por padrão, verdadeiro no compose da VPS): a cada 5 min com fixedDelay roda lembretes, resumos diários, aviso dos agendados e lembretes das tarefas; a cada 10 min com fixedDelay roda a sincronização e a importação do Google; cada job num try/catch próprio, com log do erro, para a falha de um não impedir os outros. O RecurringJob continua às 03:10. Configurar spring.task.scheduling.pool.size=2. O InternalCronController continua enquanto a produção estiver no Render e sai na V12.",
    "story": "Como Pedro, quero que lembretes, resumos e sincronização rodem sozinhos na VPS, sem depender de cron externo.",
    "arquivos": [
      "backend/src/main/java/com/porganization/notifications/InternalJobsScheduler.java",
      "backend/src/main/resources/application.yml"
    ],
    "dependencias": ["I05", "I08", "T05"],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Com a propriedade verdadeira, o scheduler existe e dispara lembretes, resumos, aviso dos agendados e lembretes de tarefas num ciclo, e Google sync e import em outro; com ela falsa ou ausente, o bean não existe." },
      { "id": "CA2", "descricao": "Se um job lança exceção, os seguintes do mesmo ciclo rodam e o erro vai para o log com o nome do job." },
      { "id": "CA3", "descricao": "Os ciclos usam fixedDelay de 5 e 10 min (nunca fixedRate), configuráveis por propriedade." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/notifications/InternalJobsSchedulerTest.java", "cenario": "Com ApplicationContextRunner: com internal-dispatch=true o bean existe; com false ou sem a propriedade, não; chamar o ciclo curto chama os 4 jobs e o longo chama sync e import (mocks)." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/notifications/InternalJobsSchedulerTest.java", "cenario": "ReminderDispatcher lança RuntimeException → os outros 3 ainda são chamados e o log (OutputCaptureExtension) cita 'lembretes'." },
      { "id": "T3", "criterio": "CA3", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/notifications/InternalJobsSchedulerTest.java", "cenario": "Por reflexão, os dois métodos têm @Scheduled com fixedDelayString apontando para propriedades com padrão PT5M e PT10M e sem fixedRate." }
    ]
  },
  {
    "id": "V08",
    "etapa": "9-vps",
    "titulo": "Perfil de produção para a VPS e banco sem o Supabase",
    "acao": "Tirar baseline-on-migrate e baseline-version 0 do Flyway (só existiam pelo schema public do Supabase; no Supabase atual o histórico já existe, então nada muda lá) e trocar o FlywaySupabaseBaselineIT por um teste que aplica V1 até a última versão num Postgres 17 vazio. Ajustar application-prod.yml para o banco local na rede do Docker (sem sslmode, pool 5) e o Dockerfile para MaxRAMPercentage=65 (container de 768 MB), mantendo SerialGC e TieredStopAtLevel=1 por ser 1 vCPU. Atualizar os comentários que falam do Render e do Supabase nesses arquivos.",
    "story": "Como Pedro, quero a API pronta para rodar com o Postgres da VPS sem gambiarras do Supabase.",
    "arquivos": [
      "backend/src/main/resources/application.yml",
      "backend/src/main/resources/application-prod.yml",
      "backend/Dockerfile",
      "backend/src/test/java/com/porganization/FlywaySupabaseBaselineIT.java",
      "backend/src/test/java/com/porganization/FlywayCleanDatabaseIT.java"
    ],
    "dependencias": [],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Num Postgres 17 vazio, a API sobe e o flyway_schema_history tem todas as versões de V1 à última, sem linha de baseline, e o Hibernate valida o esquema." },
      { "id": "CA2", "descricao": "application.yml não tem mais baseline-on-migrate nem baseline-version." },
      { "id": "CA3", "descricao": "A imagem Docker sobe com MaxRAMPercentage=65, UseSerialGC e TieredStopAtLevel=1 e o smoke-docker continua passando." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/FlywayCleanDatabaseIT.java", "cenario": "Dado o Testcontainers Postgres 17 vazio, quando o contexto sobe, então flyway_schema_history tem uma linha por arquivo V*.sql, nenhuma com type BASELINE, e o contexto carregou (ddl-auto=validate)." },
      { "id": "T2", "criterio": "CA2", "tipo": "unitario", "arquivo": "backend/src/test/java/com/porganization/FlywayCleanDatabaseIT.java", "cenario": "Lendo application.yml do classpath, as chaves spring.flyway.baseline-on-migrate e spring.flyway.baseline-version não existem." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "scripts/smoke-docker.sh", "cenario": "Dado a imagem construída, quando o smoke roda, então /api/health responde UP e o comando java do container contém MaxRAMPercentage=65, UseSerialGC e TieredStopAtLevel=1." }
    ]
  },
  {
    "id": "V09",
    "etapa": "9-vps",
    "titulo": "Docker Compose da VPS e deploy pelo GitHub Actions",
    "acao": "Criar deploy/docker-compose.yml com porg-postgres (postgres:17 com tag exata, sem ports, volume nomeado, healthcheck, mem_limit 512m e parâmetros de memória pequenos) e porg-api (imagem ghcr.io/<dono>/porganization-api:${IMAGE_TAG}, sem ports, mem_limit 768m, cpus 0.75, healthcheck em /api/health, porganization.jobs.internal-dispatch=true), na rede interna porg_internal; só a API entra também na rede externa do Traefik (${TRAEFIK_NETWORK}), com labels traefik.enable, traefik.docker.network, router Host(`porg-api.lynxpdv.cloud`) && PathPrefix(`/api`), entrypoint websecure e certresolver ${TRAEFIK_CERTRESOLVER}; logs json-file com rotação. Criar deploy/.env.example com todas as variáveis sem valores sensíveis. No backend.yml, um job deploy só em push na main com mudança no backend e só se vars.VPS_DEPLOY_ENABLED == 'true': build e push no GHCR com tags sha-<commit> e latest, e via SSH (usuário deploy) docker compose pull/up da API, espera o healthcheck ficar healthy e, se não ficar em 90 s, volta para a tag de .current_tag e falha.",
    "story": "Como Pedro, quero que cada merge na main atualize a API na VPS sozinho e volte atrás se a versão nova não subir.",
    "arquivos": [
      "deploy/docker-compose.yml",
      "deploy/.env.example",
      "deploy/deploy.sh",
      ".github/workflows/backend.yml",
      "scripts/test-deploy-compose.sh",
      "scripts/check-secrets.sh"
    ],
    "dependencias": [],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "`docker compose -f deploy/docker-compose.yml config` valida com o .env.example; nenhum serviço publica ports; o Postgres não está na rede do Traefik; as duas imagens têm tag explícita (sem latest no Postgres)." },
      { "id": "CA2", "descricao": "A API tem as labels do Traefik com traefik.docker.network, Host porg-api.lynxpdv.cloud e PathPrefix /api, entrypoint websecure e certresolver por variável; mem_limit e healthcheck nos dois serviços." },
      { "id": "CA3", "descricao": "deploy/deploy.sh sobe a tag nova, espera healthy e grava .current_tag; se o healthcheck não passa em 90 s, sobe de volta a tag anterior e sai com erro." },
      { "id": "CA4", "descricao": "O job deploy só roda em push na main, com mudança no backend, depois dos jobs de teste e com VPS_DEPLOY_ENABLED; usa só secrets (VPS_HOST, VPS_USER, VPS_SSH_KEY) e o GITHUB_TOKEN para o GHCR." },
      { "id": "CA5", "descricao": "deploy/.env.example não tem valor em nenhuma variável sensível e o check-secrets passa." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "scripts/test-deploy-compose.sh", "cenario": "Com o .env.example copiado e valores fictícios, `docker compose config --format json` sai 0; o JSON não tem ports em nenhum serviço; porg-postgres só está em porg_internal; a imagem do Postgres não termina em :latest." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "scripts/test-deploy-compose.sh", "cenario": "Nas labels da API existem traefik.docker.network, a regra com Host(`porg-api.lynxpdv.cloud`) && PathPrefix(`/api`), entrypoints=websecure e certresolver; os dois serviços têm mem_limit e healthcheck." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "scripts/test-deploy-compose.sh", "cenario": "Com um docker falso no PATH: tag nova healthy → .current_tag atualizado e saída 0; tag nova sempre unhealthy → up com a tag antiga e saída diferente de 0." },
      { "id": "T4", "criterio": "CA4", "tipo": "integracao", "arquivo": "scripts/test-deploy-compose.sh", "cenario": "Lendo .github/workflows/backend.yml (yq): o job deploy tem needs com os jobs de teste, if com refs/heads/main, push e vars.VPS_DEPLOY_ENABLED, e permissions packages: write." },
      { "id": "T5", "criterio": "CA5", "tipo": "integracao", "arquivo": "scripts/test-check-secrets.sh", "cenario": "check-secrets roda em deploy/.env.example e passa; com DB_PASSWORD=abc nele, falha." }
    ]
  },
  {
    "id": "V10",
    "etapa": "9-vps",
    "titulo": "Backup do banco e segurança da VPS",
    "acao": "Criar deploy/backup/porg-backup.sh (pg_dump -Fc do banco inteiro de dentro do porg-postgres, restic backup para o repositório do RESTIC_REPOSITORY, retenção 7 diários, 4 semanais e 6 mensais, e só 2 dias de cópia local), o timer systemd diário às 03:30 (deploy/backup/porg-backup.service e .timer) e deploy/backup/porg-restore-check.sh, que restaura o último snapshot num Postgres descartável e compara a contagem de linhas. Escrever docs/deploy-vps.md com o passo a passo: usuário deploy com chave SSH, SSH sem senha e sem root (conferindo antes se o deploy do Lynx usa root), ufw e Firewall do hPanel liberando só 22, 80 e 443, fail2ban com backend systemd, swap de 2 GB, unattended-upgrades sem reboot automático, como descobrir a rede e o certresolver do Traefik com docker inspect sem alterar nada, o bucket do Cloudflare R2 e onde guardar os segredos.",
    "story": "Como Pedro, quero backup diário fora da VPS e a VPS protegida, sem arriscar o Lynx PDV que roda nela.",
    "arquivos": [
      "deploy/backup/porg-backup.sh",
      "deploy/backup/porg-restore-check.sh",
      "deploy/backup/porg-backup.service",
      "deploy/backup/porg-backup.timer",
      "docs/deploy-vps.md",
      "scripts/test-backup.sh"
    ],
    "dependencias": [],
    "status": "concluida",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "porg-backup.sh gera o dump, cria um snapshot restic e aplica a retenção; sai com erro se o pg_dump falhar (set -euo pipefail), sem criar snapshot vazio." },
      { "id": "CA2", "descricao": "porg-restore-check.sh restaura o último snapshot num Postgres temporário e confirma que as tabelas têm as mesmas contagens do banco de origem." },
      { "id": "CA3", "descricao": "O timer roda todo dia às 03:30 com Persistent=true e o service é oneshot com o arquivo de ambiente fora do repositório." },
      { "id": "CA4", "descricao": "docs/deploy-vps.md cobre todos os itens de segurança e diz explicitamente para não reiniciar nem editar o compose do Traefik nem o do pdv-backend." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "scripts/test-backup.sh", "cenario": "Com um postgres:17 descartável chamado porg-postgres com 2 tabelas e um repositório restic local: o backup cria 1 snapshot; com o container parado, o script sai diferente de 0 e continua 1 snapshot." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "scripts/test-backup.sh", "cenario": "Depois do backup, porg-restore-check.sh sai 0 e imprime as contagens iguais; apagando linhas no container restaurado antes da comparação, sai diferente de 0." },
      { "id": "T3", "criterio": "CA3", "tipo": "unitario", "arquivo": "scripts/test-backup.sh", "cenario": "systemd-analyze verify (ou grep, se indisponível) nos arquivos: OnCalendar=*-*-* 03:30:00, Persistent=true, Type=oneshot e EnvironmentFile=/etc/porganization/backup.env." },
      { "id": "T4", "criterio": "CA4", "tipo": "unitario", "arquivo": "scripts/test-backup.sh", "cenario": "docs/deploy-vps.md contém as seções SSH, Firewall, fail2ban, Swap, Traefik, Backup e Segredos, e o aviso sobre o Traefik e o pdv-backend." }
    ]
  },
  {
    "id": "V11",
    "etapa": "9-vps",
    "titulo": "Primeira subida na VPS com o banco vazio",
    "acao": "O projeto do Supabase foi excluído, então não há dados nem usuários para migrar: a VPS começa com o banco vazio criado pelo Flyway e a conta é criada de novo pelo app. Criar deploy/docker-compose.test.yml (override do compose da VPS para rodar fora dela: rede local no lugar da rede do Traefik, porta da API só em 127.0.0.1, um Mailpit como SMTP e require-email-confirmation ligado) e scripts/test-primeira-subida.sh, que faz o docker build da imagem de produção, sobe porg-postgres e porg-api com o compose da VPS mais o override e um .env de teste gerado na hora (chave EC descartável), espera o healthcheck e ensaia o caminho da primeira conta pela API; no fim derruba tudo, inclusive os volumes. Criar deploy/confirmar-conta.sh <email>, que roda na VPS (docker exec no porg-postgres) e confirma uma conta ainda não confirmada, para o caso de o SMTP não funcionar no primeiro dia. Acrescentar a seção 'Primeira subida' em docs/deploy-vps.md.",
    "story": "Como Pedro, quero subir a produção na VPS com o banco vazio e criar minha conta de novo, sabendo antes da virada que o stack inteiro funciona.",
    "arquivos": [
      "deploy/docker-compose.test.yml",
      "scripts/test-primeira-subida.sh",
      "deploy/confirmar-conta.sh",
      "docs/deploy-vps.md",
      "scripts/check-docs-vps.sh"
    ],
    "dependencias": ["V02", "V03", "V09", "V10"],
    "status": "concluida",
    "nota": "Reescrita em 2026-12-07: o projeto do Supabase foi excluído (confirmado pelo Pedro), então a migração de dados e usuários saiu da etapa.",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "Com o compose da VPS mais o override de teste e um Postgres vazio, a imagem de produção sobe healthy, o flyway_schema_history tem todas as versões de V1 à última sem linha de baseline e o banco não tem schemas do Supabase (auth, storage)." },
      { "id": "CA2", "descricao": "O caminho da primeira conta funciona contra esse stack: cadastro 202; o e-mail chega no Mailpit com o link ${APP_URL}/confirmar-email?token=; confirmar 204; login 200; GET /api/me 200 com o mesmo id do token; criar e listar um compromisso; logout 204; renovar com o refresh token do logout dá 401." },
      { "id": "CA3", "descricao": "deploy/confirmar-conta.sh <email> confirma uma conta não confirmada (o login passa de 403 email_not_confirmed para 200), não mexe em conta já confirmada, acha a conta sem diferenciar maiúsculas, sai diferente de 0 para e-mail sem conta e não imprime hash nem token." },
      { "id": "CA4", "descricao": "docs/deploy-vps.md tem a seção 'Primeira subida' (gerar AUTH_JWT_PRIVATE_KEY, preencher o .env, subir, criar a conta pelo app, confirmar pelo e-mail ou pelo confirmar-conta.sh) e não fala mais em exportar ou importar dados do Supabase." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "integracao", "arquivo": "scripts/test-primeira-subida.sh", "cenario": "Depois do docker compose up com o override, porg-api fica healthy em até 120 s; select count(*) do flyway_schema_history = número de arquivos V*.sql e nenhuma linha com type BASELINE; select de schemas não traz auth nem storage." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "scripts/test-primeira-subida.sh", "cenario": "curl em 127.0.0.1: signup de primeira@teste.local → 202; API do Mailpit devolve o e-mail com o token; confirm → 204; login → 200 com accessToken; /api/me → 200 e id igual ao sub; POST e GET de compromisso → 201 e lista com 1; logout → 204; refresh com o token do logout → 401." },
      { "id": "T3", "criterio": "CA3", "tipo": "integracao", "arquivo": "scripts/test-primeira-subida.sh", "cenario": "Signup de outra conta sem confirmar → login 403; confirmar-conta.sh com o e-mail em maiúsculas (apontado para o container do teste) → sai 0 e login 200; rodar de novo → sai 0 sem mudar email_confirmed_at; e-mail inexistente → sai diferente de 0; a saída não contém $2a$ nem o token." },
      { "id": "T4", "criterio": "CA4", "tipo": "unitario", "arquivo": "scripts/check-docs-vps.sh", "cenario": "docs/deploy-vps.md contém a seção 'Primeira subida', cita confirmar-conta.sh e AUTH_JWT_PRIVATE_KEY e não contém export-supabase nem import-vps." }
    ]
  },
  {
    "id": "V12",
    "etapa": "9-vps",
    "titulo": "Virada para a VPS e limpeza do Render",
    "acao": "Escrever docs/virada-vps.md com o roteiro da virada (ensaio com scripts/test-primeira-subida.sh, dry-run num Preview da Vercel, desligar o cron externo e suspender o Render, subir o stack na VPS com o banco vazio, publicar o frontend, criar a conta pelo app, smoke test, e como voltar atrás: deploy anterior na VPS e deployment anterior na Vercel, já que não há mais Render nem Supabase para onde voltar). Apontar environment.ts para https://porg-api.lynxpdv.cloud/api, trocar o redirect do Google para a URL nova, tirar o InternalCronController, o CRON_SECRET e a liberação de /internal/** do SecurityConfig, apagar render.yaml e atualizar o README, docs/arquitetura.md e a seção 1 deste plano para a arquitetura nova. Criar scripts/smoke-prod.sh. Esta spec só é feita depois da virada manual.",
    "story": "Como Pedro, quero colocar a produção de volta no ar, agora na VPS, com um roteiro claro e um jeito de desfazer um deploy ruim.",
    "arquivos": [
      "docs/virada-vps.md",
      "scripts/smoke-prod.sh",
      "frontend/src/environments/environment.ts",
      "backend/src/main/java/com/porganization/notifications/InternalCronController.java",
      "backend/src/main/java/com/porganization/security/SecurityConfig.java",
      "backend/src/main/resources/application.yml",
      "render.yaml",
      ".env.example",
      "README.md",
      "docs/arquitetura.md",
      "PLANO_IMPLEMENTACAO.md"
    ],
    "dependencias": ["V05", "V06", "V07", "V08", "V09", "V10", "V11"],
    "status": "em_revisao",
    "criterios_de_aceite": [
      { "id": "CA1", "descricao": "scripts/smoke-prod.sh contra https://porg-api.lynxpdv.cloud passa: /api/health 200 com certificado válido, /internal/reminders/dispatch e /actuator/env 404 por fora, e api.lynxpdv.cloud (Lynx) continua respondendo." },
      { "id": "CA2", "descricao": "environment.ts aponta para https://porg-api.lynxpdv.cloud/api e não há mais render.yaml, InternalCronController, CRON_SECRET nem /internal/** no código e na configuração." },
      { "id": "CA3", "descricao": "docs/virada-vps.md tem os passos com horário relativo (T-5, T0...), os comandos de conferência e o roteiro de volta atrás; a arquitetura documentada não cita mais Render nem Supabase como produção." }
    ],
    "testes_dos_criterios": [
      { "id": "T1", "criterio": "CA1", "tipo": "e2e", "arquivo": "scripts/smoke-prod.sh", "cenario": "Rodado depois da virada, sai 0; apontado para um host sem TLS válido, sai diferente de 0." },
      { "id": "T2", "criterio": "CA2", "tipo": "integracao", "arquivo": "backend/src/test/java/com/porganization/security/SecurityConfigTest.java", "cenario": "POST /internal/reminders/dispatch → 401 (sem rota liberada); uma busca por CRON_SECRET e render.yaml no repositório (fora do histórico do plano) não encontra nada." },
      { "id": "T3", "criterio": "CA3", "tipo": "unitario", "arquivo": "scripts/check-docs-vps.sh", "cenario": "docs/virada-vps.md contém as marcas T-5 e T0 e a seção 'Voltar atrás'; docs/arquitetura.md não contém 'Render' nem 'Supabase Auth' fora da seção de histórico." }
    ]
  }
]
```

## 5. Resumo da ordem

| Etapa | Specs | Resultado ao final |
|---|---|---|
| 1 Base | B01 a B16 | Login funcionando, navegação, CI, deploy no Render/Vercel/Supabase, proteção contra vazamento de segredos e apagar os dados de uma seção |
| 2 Compromissos | C01 a C10 | Criação rápida, recorrência, visões Hoje/Semana/Mês/Ano, tela Hoje com compromissos |
| 3 Estudos | E01 a E17 | Matérias com tags e prioridade, aulas definidas na ordem do curso, timer, revisões em mini aula agendadas pelo FSRS, agenda de estudos por dia, semana e mês e plano da semana gerado e ajustável, com a aula da vez pronta para estudar e pré-requisitos entre matérias |
| 4 Finanças | F01 a F22, F24 e F25 | Contas, transações, cartão com parcelas e faturas, fixos, orçamentos, metas e dashboard |
| 5 Integrações | I01 a I08 | Lembretes por push e e-mail, resumo diário e Google Calendar nos dois sentidos |
| 6 Tarefas diárias | T01 a T07 | Hábitos recorrentes com checklist na tela Hoje, sequência, % do mês, lembrete, cronômetro e resumo diário |
| 7 Design | U01 | App no Intelly Design System: tema, tela Hoje em painel, agenda semanal, gráficos e tema escuro |
| 8 Estatísticas | S01 | Tela com o progresso de tarefas (mapa de calor), estudos e finanças por período |
| 9 Migração para a VPS | V01 a V12 | Login próprio na API, API e Postgres na VPS da Hostinger atrás do Traefik, deploy automático, backup diário e virada sem Render nem Supabase |

Total: 96 specs. A B13 (proteção de segredos) entrou depois do plano original e vem logo após a B01, antes de qualquer credencial existir. A E05 (FSRS) não depende de nada e pode ser feita a qualquer momento, inclusive como exercício de Java puro antes da etapa 3.

As versões das migrações (V1 a V21) assumem a ordem das etapas. Se uma spec for feita fora de ordem, renumere as migrações pendentes antes do merge para o Flyway não encontrar versões fora de sequência.

## 6. Revisão da stack (2026-09-29)

Correções aplicadas depois de conferir o plano contra Spring Boot 4, Angular 21+ e Supabase:

| # | Problema | Correção | Specs |
|---|---|---|---|
| 1 | Tabelas em `public` ficavam expostas pela Data API do Supabase com a anon key do frontend | RLS ativo sem policies em toda tabela, com teste que barra migração nova sem RLS | B03 (CA4) |
| 2 | JWKS do Supabase vem vazio com a chave legada HS256; issuer e audience não eram validados | JWT Signing Keys assimétricas, `SUPABASE_ISSUER` e audience `authenticated` | B04 (CA4), B11 |
| 3 | Conexão direta do Supabase é só IPv6 (o Render não tem) e o pooler transaction quebra JDBC e Flyway | Session pooler na porta 5432, pool pequeno, Testcontainers com Postgres 17 | B03, B11 |
| 4 | Boot 4 modularizou os starters; só `flyway-core` não é autoconfigurado | Starters modulares, `spring-boot-starter-flyway` + `flyway-database-postgresql` | B02 |
| 5 | Jackson 3 serializa `BigDecimal` como número | `JacksonConfig` com `BigDecimal` como string | F01 |
| 6 | Dependências usadas mas fora da stack | Spring Mail, Thymeleaf, GreenMail, web-push + BouncyCastle, WireMock | I02, I03 |
| 7 | `fakeAsync`/`tick` não funcionam em app zoneless com Vitest | Teste do timer com `vi.useFakeTimers()` | E09 (T1) |
| 8 | `ng new` gera `app.ts` sem sufixo e sem `environments/` | Schematics com sufixo de tipo e `ng generate environments` | B06 |
| 9 | FK de `card_statement_id` antes de existir `card_statements` | Coluna sem FK na F03; FK adicionada na V11 | F03, F05 |
| 10 | `user_settings` não tinha a coluna de e-mail usada pelos lembretes | `email` na V1, preenchido pelo GET /api/me | B03, B04 (CA5), I02 |
| 11 | `sync_pending` não aparecia em nenhuma migração | V20 adiciona `google_event_id` e `sync_pending` | I07 |
| 12 | Specs com componentes Angular sem `conceito_angular` | Conceito adicionado | E11, F16, I04, I06 |
| 13 | Repositório público sem barreiras contra commit de segredos | Spec nova com check-secrets, hook pre-commit, gitleaks no CI, push protection e ruleset da main; Actuator sem valores; publishable key no frontend; segredos do Render com `sync: false` | B13, B02, B03, B06, B11 |
