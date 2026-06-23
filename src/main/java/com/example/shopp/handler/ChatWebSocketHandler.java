package com.example.shopp.handler;

import com.example.shopp.model.ChatMessage;
import com.example.shopp.model.User;
import com.example.shopp.repository.ChatRepository;
import com.example.shopp.repository.UserRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

@Component
public class ChatWebSocketHandler extends TextWebSocketHandler {

    private final List<WebSocketSession> sessions = new CopyOnWriteArrayList<>();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private ChatRepository chatRepository;

    @Autowired
    private UserRepository userRepository;

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        sessions.add(session);
        System.out.println("Thiết bị mới kết nối Socket: " + session.getId());
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws Exception {
        String payload = message.getPayload();

        Map<String, String> data = objectMapper.readValue(payload, Map.class);

        String sender = data.get("sender");
        String receiver = data.get("receiver");
        String content = data.get("content");

        if (content == null || content.trim().isEmpty()) return;

        ChatMessage chatMsg = new ChatMessage();
        chatMsg.setSender(sender);
        chatMsg.setReceiver(receiver);
        chatMsg.setContent(content);
        chatMsg.setTimestamp(LocalDateTime.now());

        User senderUser = userRepository.findByUsername(sender).orElse(null);
        if (senderUser != null) {
            String groupId = "ADMIN".equals(senderUser.getRole()) ? senderUser.getId() : senderUser.getAdminId();
            chatMsg.setAdminGroupId(groupId);
        }

        chatRepository.save(chatMsg);

        Map<String, Object> broadcastData = new HashMap<>();
        broadcastData.put("sender", sender);
        broadcastData.put("receiver", receiver);
        broadcastData.put("content", content);
        String jsonResponse = objectMapper.writeValueAsString(broadcastData);

        for (WebSocketSession webSocketSession : sessions) {
            if (webSocketSession.isOpen()) {
                webSocketSession.sendMessage(new TextMessage(jsonResponse));
            }
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) throws Exception {
        sessions.remove(session);
        System.out.println("Thiết bị đã ngắt kết nối Socket: " + session.getId());
    }
}