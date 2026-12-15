package com.maraberto.identity.infra.security;

import com.maraberto.shared.security.web.ApiAccessDeniedHandler;
import com.maraberto.shared.security.web.ApiAuthenticationEntryPoint;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * Regras de autorização por área e por papel (ADR-009).
 *
 * <p>A sessão é stateless: o access token vai no header e o refresh no cookie
 * {@code Path=/api/v1/auth; SameSite=Strict}, o que dispensa CSRF para as rotas
 * de sessão. A autorização real acontece aqui e no escopo de cada serviço — a
 * guarda de rota do frontend é só experiência de uso.
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(JwtProperties.class)
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthFilter;
    private final ApiAuthenticationEntryPoint authenticationEntryPoint;
    private final ApiAccessDeniedHandler accessDeniedHandler;
    private final Environment environment;

    public SecurityConfig(
            JwtAuthenticationFilter jwtAuthFilter,
            ApiAuthenticationEntryPoint authenticationEntryPoint,
            ApiAccessDeniedHandler accessDeniedHandler,
            Environment environment) {
        this.jwtAuthFilter = jwtAuthFilter;
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
        this.environment = environment;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        // Utilitários e superfícies públicas.
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .requestMatchers("/actuator/health/**", "/actuator/info").permitAll()
                        // Scrape do Prometheus (ADR-032): sem JWT, mas a exposição
                        // é restrita à rede interna — o Nginx nunca projeta
                        // /actuator e a produção não publica a porta do backend.
                        .requestMatchers(HttpMethod.GET, "/actuator/prometheus").permitAll()
                        // Demais métricas (JVM, HTTP, pools) são de operação, não de campo:
                        // qualquer sessão autenticada as lia, inclusive LIFEGUARD.
                        .requestMatchers("/actuator/**").hasRole("ADMIN")
                        // Swagger/OpenAPI só é público em perfis explícitos `dev`/`local` (F-03);
                        // nos demais ambientes exige ADMIN (além de vir desligado por padrão).
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**")
                        .access((authentication, context) ->
                                new org.springframework.security.authorization.AuthorizationDecision(
                                        environment.acceptsProfiles(Profiles.of("dev", "local"))
                                                || authentication.get().getAuthorities().stream()
                                                        .anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()))))
                        // Sessão: login/refresh/logout são públicos (o cookie é a prova);
                        // /me exige access token válido.
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/password-reset/status").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/auth/login",
                                "/api/v1/auth/mfa/verify",
                                "/api/v1/auth/mfa/recovery/request",
                                "/api/v1/auth/mfa/recovery/confirm",
                                "/api/v1/auth/refresh",
                                "/api/v1/auth/logout",
                                "/api/v1/auth/password-reset/request",
                                "/api/v1/auth/password-reset/confirm").permitAll()
                        .requestMatchers(HttpMethod.POST,
                                "/api/v1/auth/mfa/setup",
                                "/api/v1/auth/mfa/confirm",
                                "/api/v1/auth/mfa/disable",
                                "/api/v1/auth/mfa/recovery-codes/regenerate").hasAnyRole("LIFEGUARD", "COORDINATOR", "ADMIN")
                        .requestMatchers(HttpMethod.DELETE,
                                "/api/v1/auth/mfa/trusted-devices").hasAnyRole("LIFEGUARD", "COORDINATOR", "ADMIN")
                        .requestMatchers("/api/v1/auth/me").authenticated()
                        // Rotas públicas do banhista (POST cria SOS; GET/PATCH usam clientRequestId UUID v4 como capability - ADR-001).
                        .requestMatchers(HttpMethod.POST, "/api/v1/emergency-calls/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/emergency-calls/*").permitAll()
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/emergency-calls/*/location").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/beaches/**").permitAll()
                        .requestMatchers(HttpMethod.GET,
                                "/api/v1/stations/**",
                                "/api/v1/flags/**",
                                // Alerta de sinalização lançada fora do mapeamento: o
                                // banhista vê o ponto mesmo sem praia cadastrada.
                                "/api/v1/unmapped-signals/**",
                                // A foto da sinalização aparece no mapa e na ficha: leitura pública.
                                "/api/v1/media/**",
                                "/api/v1/tides/beaches/*",
                                "/api/v1/risk-zones/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/content/**").permitAll()
                        // Ocupação: amostra anônima e leitura são públicas (RF10/RNF04);
                        // observação de campo exige operador autenticado.
                        .requestMatchers(HttpMethod.POST, "/api/v1/occupancy/observations")
                        .hasAnyRole("LIFEGUARD", "COORDINATOR", "ADMIN")
                        .requestMatchers(HttpMethod.POST, "/api/v1/occupancy/samples").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/occupancy/**").permitAll()
                        .requestMatchers("/ws/**").permitAll()
                        // Áreas operacionais por papel.
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/management/**")
                        .hasAnyRole("COORDINATOR", "ADMIN")
                        // Sinalização é lançada em campo pelo guarda-vidas; a foto
                        // acompanha o lançamento e é enviada pelo mesmo operador.
                        .requestMatchers(HttpMethod.POST, "/api/v1/media/**")
                        .hasAnyRole("LIFEGUARD", "COORDINATOR", "ADMIN")
                        .requestMatchers("/api/v1/operations/flags/**",
                                "/api/v1/operations/stations",
                                "/api/v1/operations/stations/**",
                                "/api/v1/operations/risk-zones",
                                "/api/v1/operations/risk-zones/**")
                        .hasAnyRole("LIFEGUARD", "COORDINATOR", "ADMIN")
                        .requestMatchers("/api/v1/operations/**").hasAnyRole("COORDINATOR", "ADMIN")
                        .requestMatchers("/api/v1/dispatch/**")
                        .hasAnyRole("LIFEGUARD", "COORDINATOR", "ADMIN")
                        .requestMatchers("/api/v1/push/**")
                        .hasAnyRole("LIFEGUARD", "COORDINATOR", "ADMIN")
                        // Ocorrência: o guarda-vidas lê e encerra a ficha do que
                        // atendeu; o escopo por `responder_id` é aplicado na
                        // consulta (RN15).
                        .requestMatchers("/api/v1/occurrences/**")
                        .hasAnyRole("LIFEGUARD", "COORDINATOR", "ADMIN")
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler))
                .addFilterBefore(jwtAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
