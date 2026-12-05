package com.maraberto.shared.idempotency;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class IdempotencyFilterTests {

    private IdempotencyStore store;
    private IdempotencyFilter filter;

    @BeforeEach
    void setUp() {
        store = mock(IdempotencyStore.class);
        filter = new IdempotencyFilter(store);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(
                        "user-123", "n/a", List.of(new SimpleGrantedAuthority("ROLE_LIFEGUARD"))));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void replaysCachedResponseWithoutExecutingChainAgain() throws Exception {
        when(store.findValid(anyString(), eq("user-123"), eq("POST"), eq("/api/v1/operations/flags")))
                .thenReturn(Optional.of(new IdempotencyStore.StoredResponse(
                        201, "application/json", "{\"id\":\"flag-1\"}")));

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/operations/flags");
        request.addHeader(IdempotencyFilter.HEADER_NAME, "550e8400-e29b-41d4-a716-446655440000");
        MockHttpServletResponse response = new MockHttpServletResponse();
        MockFilterChain chain = new MockFilterChain();

        filter.doFilter(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getHeader(IdempotencyFilter.REPLAYED_HEADER)).isEqualTo("true");
        assertThat(response.getContentAsString()).isEqualTo("{\"id\":\"flag-1\"}");
        assertThat(chain.getRequest()).isNull();
        verify(store, never()).save(anyString(), anyString(), anyString(), anyString(), anyInt(), anyString(), anyString());
    }

    @Test
    void savesSuccessfulResponseOnFirstRequest() throws Exception {
        when(store.findValid(anyString(), eq("user-123"), eq("POST"), eq("/api/v1/media")))
                .thenReturn(Optional.empty());

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/media");
        request.addHeader(IdempotencyFilter.HEADER_NAME, "550e8400-e29b-41d4-a716-446655440001");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, (req, res) -> {
            jakarta.servlet.http.HttpServletResponse httpRes = (jakarta.servlet.http.HttpServletResponse) res;
            httpRes.setStatus(201);
            httpRes.setContentType("application/json");
            httpRes.getWriter().write("{\"mediaId\":\"m-1\"}");
        });

        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(response.getContentAsString()).isEqualTo("{\"mediaId\":\"m-1\"}");
        verify(store).save(
                anyString(),
                eq("user-123"),
                eq("POST"),
                eq("/api/v1/media"),
                eq(201),
                anyString(),
                eq("{\"mediaId\":\"m-1\"}"));
    }

    @Test
    void rejectsMalformedIdempotencyKey() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/v1/operations/flags");
        request.addHeader(IdempotencyFilter.HEADER_NAME, "bad key!!");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(400);
        verify(store, never()).findValid(anyString(), anyString(), anyString(), anyString());
    }
}
