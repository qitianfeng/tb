package com.tb.notification.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import com.tb.notification.service.MessageService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/messages")
public class MessageController {
    private final MessageService messageService;

    public MessageController(MessageService messageService) {
        this.messageService = messageService;
    }

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        PageValidator.validate(page, size);
        return ApiResponse.ok(messageService.list(AuthContext.userId(), page, size));
    }

    @GetMapping("/unread-count")
    public ApiResponse<Map<String, Object>> unread() {
        return ApiResponse.ok(messageService.unreadCount(AuthContext.userId()));
    }

    @PostMapping("/{id}/read")
    public ApiResponse<Void> read(@PathVariable("id") String id) {
        messageService.markRead(AuthContext.userId(), id);
        return ApiResponse.ok();
    }
}
