package com.xianguoji.server.common.websocket;

import com.xianguoji.server.common.security.StaffSessions;
import org.junit.jupiter.api.Test;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.WebSocketSession;

import java.util.Map;
import static org.mockito.Mockito.*;

class StaffSocketTest {
    @Test void revokedSessionGetsNoFurtherMessages() throws Exception {
        var sessions = mock(StaffSessions.class);
        var handler = new AdminWebSocketHandler(sessions);
        var socket = mock(WebSocketSession.class);
        when(socket.getId()).thenReturn("socket");
        when(socket.isOpen()).thenReturn(true);
        when(socket.getAttributes()).thenReturn(Map.of("role","staff","staffRole","admin","sid",1L,
                "device","device","expiresAt",Long.MAX_VALUE));
        when(sessions.active(1L, "device", "admin")).thenReturn(true, false);
        handler.afterConnectionEstablished(socket);
        handler.broadcastToAdmin("first");
        verify(socket).sendMessage(any());
        handler.broadcastToAdmin("second");
        verify(socket, times(1)).sendMessage(any());
        verify(socket).close(CloseStatus.POLICY_VIOLATION);
    }
}
