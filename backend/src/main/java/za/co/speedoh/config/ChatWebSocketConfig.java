package za.co.speedoh.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import za.co.speedoh.chat.ChatHandshakeInterceptor;
import za.co.speedoh.chat.ChatWebSocketHandler;

@Configuration
@EnableWebSocket
public class ChatWebSocketConfig implements WebSocketConfigurer {

    private final ChatWebSocketHandler chatWebSocketHandler;
    private final ChatHandshakeInterceptor chatHandshakeInterceptor;
    private final ChatProperties chatProperties;

    public ChatWebSocketConfig(ChatWebSocketHandler chatWebSocketHandler,
                               ChatHandshakeInterceptor chatHandshakeInterceptor,
                               ChatProperties chatProperties) {
        this.chatWebSocketHandler = chatWebSocketHandler;
        this.chatHandshakeInterceptor = chatHandshakeInterceptor;
        this.chatProperties = chatProperties;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(chatWebSocketHandler, "/chat")
                .addInterceptors(chatHandshakeInterceptor)
                .setAllowedOrigins(chatProperties.allowedOrigins()
                        .toArray(String[]::new));
    }
}
