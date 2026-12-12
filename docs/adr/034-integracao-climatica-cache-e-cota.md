# ADR-034: Integração Climática Opcional, Cache Compartilhado e Controle de Cota

- **Status:** Aceita
- **Data:** 2026-12-12
- **Contexto:** O RF30 exige exibição de condições meteorológicas, previsão resumida e recomendações por área de banho. Provedores gratuitos como OpenWeather e Google Weather impõem limites rígidos (ex.: 1.000 chamadas gratuitas/dia). Além disso, cada implantação estadual/municipal deve decidir se habilita o recurso e fornecer seu próprio token de API na área de TI (`/admin`), sem expor credenciais no cliente nem gerar chamadas por usuário.

## Decisão

1. **Recurso opcional gerenciado pela TI (`/admin/clima`):**
   - Tabela `weather_integration_config` (linha única `id = 1`, migration `V41`).
   - O recurso inicia **desabilitado** (`enabled = false`). Ao habilitar, exige que um token de API válido seja informado (ou já esteja salvo).
   - O token é cifrado em repouso com **AES-256-GCM** via `SensitiveDataProtector` (`AAD_WEATHER_API_KEY`) e **nunca** retorna em texto claro nas respostas de API (apenas `hasApiKey` e `maskedApiKey`).
   - Suporte inicial a dois adaptadores intercambiáveis por trás de `WeatherProviderPort`: `OpenWeatherAdapter` e `GoogleWeatherAdapter` (ambos via `java.net.http.HttpClient` nativo com timeout de 4 s).

2. **Otimização de consumo e escolha do endpoint (`/data/2.5/forecast` vs One Call 3.0):**
   - **Plano gratuito padrão (sem One Call 3.0):** O `OpenWeatherAdapter` utiliza exclusivamente `/data/2.5/forecast?cnt=8&units=metric&lang=pt_br` (incluído no plano Free padrão de 60 chamadas/minuto sem necessidade de cartão de crédito), evitando a One Call API 3.0 (que reduz a cota gratuita para 1.000/dia e exige cartão). Com 1 única requisição por área a cada ciclo de TTL, obtemos condição atual e previsão de 24h (a cada 3h).
   - **Cache persistente compartilhado (`weather_cache`):** Todos os banhistas e guarda-vidas leem o mesmo cache por `beach_id` em JSONB. O TTL é configurável na TI (mínimo 15 min, padrão 60 min). Com 17 áreas de banho e TTL de 60 min, o consumo máximo teórico é ~408 chamadas/dia, mantendo folga confortável abaixo de 1.000/dia.
   - **Coalescência de concorrência (`ReentrantLock` por `beach_id`):** Quando o cache expira e múltiplos usuários consultam a mesma praia simultaneamente, apenas 1 requisição externa é disparada; as demais aguardam e reutilizam o resultado recém-gravado.
   - **Cota diária atômica e degradação graciosa (`stale: true`):** Antes de chamar o provedor, `WeatherService` executa incremento atômico (`daily_calls_count < daily_limit`, padrão 900 para margem de segurança, com reset automático ao virar a data UTC). Se o teto diário for atingido ou o provedor falhar/der timeout, o backend retorna o último registro em cache marcado com `stale: true` ("Desatualizado").

3. **Recomendações e exibição:**
   - `WeatherRecommendationEngine` gera recomendações objetivas em PT-BR (ventos fortes, chuva/trovoada, UV/calor) complementando a bandeira do posto.
   - Endpoint público `GET /api/v1/beaches/{beachId}/weather` nunca recebe coordenadas do usuário e retorna `enabled: false` quando desabilitado na TI.

## Consequências

- Implantadores têm controle total de custos e responsabilidade sobre a chave na área de TI.
- Picos de acesso simultâneo de banhistas em feriados não multiplicam chamadas à API externa.
- Testes unitários em `WeatherServiceTest` cobrem o comportamento de desabilitado, validação de token obrigatório, cache hit, teto diário com fallback `stale` e falha de provedor.
