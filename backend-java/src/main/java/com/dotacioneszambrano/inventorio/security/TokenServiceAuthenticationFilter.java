package com.dotacioneszambrano.inventorio.security;

import com.dotacioneszambrano.inventorio.entity.Usuario;
import com.dotacioneszambrano.inventorio.repository.UsuarioRepository;
import com.dotacioneszambrano.inventorio.repository.UserRoleRepository;
import com.dotacioneszambrano.inventorio.service.TokenServiceClient;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Objects;

@Component
public class TokenServiceAuthenticationFilter extends OncePerRequestFilter {

    private static final String VOICE_ASSISTANT_PATH = "/api/voice-assistant/";

    private final TokenServiceClient tokenServiceClient;
    private final UsuarioRepository usuarioRepository;
    private final UserRoleRepository userRoleRepository;

    public TokenServiceAuthenticationFilter(TokenServiceClient tokenServiceClient,
                                             UsuarioRepository usuarioRepository,
                                             UserRoleRepository userRoleRepository) {
        this.tokenServiceClient = tokenServiceClient;
        this.usuarioRepository = usuarioRepository;
        this.userRoleRepository = userRoleRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.startsWith("Bearer ")) {
            try {
                TokenServiceClient.AccessTokenClaims claims =
                        tokenServiceClient.validateOrRefreshUserToken(authorization.substring(7).trim());
                Usuario account = usuarioRepository.findById(claims.userId()).orElse(null);
                if (account != null && account.getIdEstado() != null && account.getIdEstado() == 1) {
                    List<Integer> currentRoles = userRoleRepository.findActiveRoleIds(account.getIdUsuario())
                            .stream().distinct().sorted().toList();
                    if (!currentRoles.isEmpty()) {
                        AuthenticatedUser user = new AuthenticatedUser(
                                account.getIdUsuario(), account.getUsuario(), currentRoles);
                        List<SimpleGrantedAuthority> authorities = currentRoles.stream()
                                .map(RoleIds::authority)
                                .map(SimpleGrantedAuthority::new)
                                .toList();
                        SecurityContextHolder.getContext().setAuthentication(
                                UsernamePasswordAuthenticationToken.authenticated(user, null, authorities));
                        if (claims.replacementToken() != null) {
                            response.setHeader("X-Access-Token", claims.replacementToken());
                        }
                        if (request.getRequestURI().startsWith(VOICE_ASSISTANT_PATH)) {
                            bindVoiceSession(request, user);
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                SecurityContextHolder.clearContext();
            }
        }
        filterChain.doFilter(request, response);
    }

    private static void bindVoiceSession(HttpServletRequest request, AuthenticatedUser user) {
        HttpSession session = request.getSession(false);
        Object currentUserId = session == null ? null : session.getAttribute("idUsuario");
        if (session != null && currentUserId != null
                && !Objects.equals(currentUserId, user.idUsuario())) {
            session.invalidate();
            session = null;
        }
        if (session == null) session = request.getSession(true);
        session.setAttribute("idUsuario", user.idUsuario());
        session.setAttribute("usuario", user.username());
    }
}
