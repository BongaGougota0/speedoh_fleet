package za.co.speedoh.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import za.co.speedoh.chat.ChatHandshakeInterceptor;
import za.co.speedoh.chat.ChatWebSocketHandler;
import za.co.speedoh.fleet.FleetHandshakeInterceptor;
import za.co.speedoh.fleet.FleetWebSocketHandler;
import za.co.speedoh.presence.PresenceHandshakeInterceptor;
import za.co.speedoh.presence.PresenceWebSocketHandler;

@Configuration
@EnableWebSocket
public class ChatWebSocketConfig implements WebSocketConfigurer {

    private final ChatWebSocketHandler chatWebSocketHandler;
    private final ChatHandshakeInterceptor chatHandshakeInterceptor;
    private final PresenceWebSocketHandler presenceWebSocketHandler;
    private final PresenceHandshakeInterceptor presenceHandshakeInterceptor;
    private final FleetWebSocketHandler fleetWebSocketHandler;
    private final FleetHandshakeInterceptor fleetHandshakeInterceptor;
    private final ChatProperties chatProperties;

    public ChatWebSocketConfig(ChatWebSocketHandler chatWebSocketHandler,
                               ChatHandshakeInterceptor chatHandshakeInterceptor,
                               PresenceWebSocketHandler presenceWebSocketHandler,
                               PresenceHandshakeInterceptor presenceHandshakeInterceptor,
                               FleetWebSocketHandler fleetWebSocketHandler,
                               FleetHandshakeInterceptor fleetHandshakeInterceptor,
                               ChatProperties chatProperties) {
        this.chatWebSocketHandler = chatWebSocketHandler;
        this.chatHandshakeInterceptor = chatHandshakeInterceptor;
        this.presenceWebSocketHandler = presenceWebSocketHandler;
        this.presenceHandshakeInterceptor = presenceHandshakeInterceptor;
        this.fleetWebSocketHandler = fleetWebSocketHandler;
        this.fleetHandshakeInterceptor = fleetHandshakeInterceptor;
        this.chatProperties = chatProperties;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        var allowedOrigins = chatProperties.allowedOrigins()
                .toArray(String[]::new);
        registry.addHandler(chatWebSocketHandler, "/chat")
                .addInterceptors(chatHandshakeInterceptor)
                .setAllowedOrigins(allowedOrigins);
        registry.addHandler(presenceWebSocketHandler, "/presence")
                .addInterceptors(presenceHandshakeInterceptor)
                .setAllowedOrigins(allowedOrigins);
        registry.addHandler(fleetWebSocketHandler, "/fleet")
                .addInterceptors(fleetHandshakeInterceptor)
                .setAllowedOrigins(allowedOrigins);
    }
}
