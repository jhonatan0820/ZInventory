package com.dotacioneszambrano.inventorio.security;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.boot.web.servlet.FilterRegistrationBean;

@Configuration
public class SecurityConfig {

    private static final String ADMIN = RoleIds.authority(RoleIds.ADMIN);
    private static final String CONSULTA = RoleIds.authority(RoleIds.CONSULTA);
    private static final String INGRESOS = RoleIds.authority(RoleIds.INGRESOS);
    private static final String VENTAS = RoleIds.authority(RoleIds.VENTAS);
    private static final String JEFE_STOCK = RoleIds.authority(RoleIds.JEFE_STOCK);
    private static final String[] INVENTORY_READERS = {ADMIN, CONSULTA, INGRESOS, VENTAS, JEFE_STOCK};
    private static final String[] ASSISTANT_USERS = INVENTORY_READERS;

    private final TokenServiceAuthenticationFilter tokenServiceAuthenticationFilter;
    private final EncryptedPayloadFilter encryptedPayloadFilter;

    public SecurityConfig(TokenServiceAuthenticationFilter tokenServiceAuthenticationFilter,
                          EncryptedPayloadFilter encryptedPayloadFilter) {
        this.tokenServiceAuthenticationFilter = tokenServiceAuthenticationFilter;
        this.encryptedPayloadFilter = encryptedPayloadFilter;
    }

    @Bean
    FilterRegistrationBean<EncryptedPayloadFilter> encryptedPayloadFilterRegistration() {
        FilterRegistrationBean<EncryptedPayloadFilter> registration = new FilterRegistrationBean<>(encryptedPayloadFilter);
        registration.setEnabled(false);
        return registration;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, exception) ->
                                writeAuthError(response, HttpServletResponse.SC_UNAUTHORIZED,
                                        "Autenticación requerida"))
                        .accessDeniedHandler((request, response, exception) ->
                                writeAuthError(response, HttpServletResponse.SC_FORBIDDEN,
                                        "No tienes permisos para esta operación")))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/", "/index.html", "/favicon.svg", "/favicon.ico", "/*.html",
                                "/*.css", "/*.js", "/voice-assistant/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/health", "/ping", "/activador", "/crypto/config").permitAll()
                        .requestMatchers(HttpMethod.GET, "/DemoAccessStatus").permitAll()
                        .requestMatchers(HttpMethod.POST, "/crypto/decrypt").permitAll()
                        .requestMatchers(HttpMethod.POST, "/Login", "/Logout",
                                "/RecuperarPassword", "/ResetPassword", "/DemoAccess").permitAll()
                        .requestMatchers(HttpMethod.GET, "/CheckSession")
                                .hasAnyAuthority(INVENTORY_READERS)
                        .requestMatchers(HttpMethod.GET, "/GetProductos", "/GetCategorias", "/GetGeneros",
                                "/GetColores", "/GetMarcas", "/GetTallas", "/GetTallasPorCategoriaGenero",
                                "/GetTallasPorCategoria", "/GetEstilosUnicos", "/GetTallasValidas",
                                "/GetNombresProductos").hasAnyAuthority(INVENTORY_READERS)
                        .requestMatchers(HttpMethod.GET, "/MovimientosInventario").hasAnyAuthority(ADMIN, JEFE_STOCK)
                        .requestMatchers(HttpMethod.GET, "/Usuarios").hasAuthority(ADMIN)
                        .requestMatchers(HttpMethod.POST, "/Usuarios", "/Usuarios/*/invitation").hasAuthority(ADMIN)
                        .requestMatchers(HttpMethod.DELETE, "/Usuarios/*").hasAuthority(ADMIN)
                        .requestMatchers(HttpMethod.GET, "/InformationGeneral", "/InformationGeneralPdf")
                                .hasAnyAuthority(ADMIN, CONSULTA, JEFE_STOCK)
                        .requestMatchers(HttpMethod.POST, "/AddProducto")
                                .hasAnyAuthority(ADMIN, INGRESOS, JEFE_STOCK)
                        .requestMatchers(HttpMethod.POST, "/EntradaStockConPrecio")
                                .hasAnyAuthority(ADMIN, JEFE_STOCK)
                        .requestMatchers(HttpMethod.POST, "/ActualizarStock")
                                .hasAnyAuthority(ADMIN, VENTAS, JEFE_STOCK)
                        .requestMatchers(HttpMethod.POST, "/DeleteProductos",
                                "/AddCategoria", "/AddColor").hasAuthority(ADMIN)
                        .requestMatchers(HttpMethod.GET, "/GetParametrizaciones",
                                "/GetDependenciasParametrizacion", "/GetOpcionesParametrizacion")
                                .hasAnyAuthority(ADMIN, JEFE_STOCK)
                        .requestMatchers(HttpMethod.POST, "/AddOpcionParametrizacion",
                                "/UpdateEstadoParametrizacion")
                                .hasAnyAuthority(ADMIN, JEFE_STOCK)
                        .requestMatchers(HttpMethod.POST, "/UpdateOpcionParametrizacion")
                                .hasAuthority(ADMIN)
                        .requestMatchers(HttpMethod.POST, "/DeleteOpcionParametrizacion")
                                .hasAuthority(ADMIN)
                        .requestMatchers("/api/voice-assistant/**").hasAnyAuthority(ASSISTANT_USERS)
                        .anyRequest().hasAuthority(ADMIN))
                .addFilterBefore(tokenServiceAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);
        http.addFilterBefore(encryptedPayloadFilter, TokenServiceAuthenticationFilter.class);
        return http.build();
    }

    private static void writeAuthError(HttpServletResponse response, int status, String message)
            throws java.io.IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write("{\"ok\":false,\"error\":\"" + message + "\"}");
    }
}

