package com.tb.notification;

import com.tb.common.web.BadRequestException;
import com.tb.common.web.PageResult;
import com.tb.notification.domain.Message;
import com.tb.notification.repository.MessageRepository;
import com.tb.notification.service.MessageService;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MessageServiceListTest {
    private static final Instant NOW = Instant.parse("2026-12-27T12:00:00Z");

    private static Message message(long id, boolean read) {
        Message m = new Message();
        m.id = id;
        m.userId = 1L;
        m.role = "BUYER";
        m.type = "ORDER_CREATED";
        m.title = "订单创建成功";
        m.content = "内容";
        m.bizType = "ORDER";
        m.bizNo = "O1";
        m.readFlag = read;
        m.createdAt = NOW;
        return m;
    }

    @Test
    void listReturnsMappedPageAndValidatesPaging() {
        MessageRepository repo = mock(MessageRepository.class);
        MessageService service = new MessageService(repo);
        when(repo.findByUserId(eq(1L), any(PageRequest.class)))
                .thenReturn(new PageImpl<>(List.of(message(7L, false)), PageRequest.of(0, 20), 1));

        PageResult<Map<String, Object>> page = service.list(1L, 1, 20);
        assertEquals(1, page.list().size());
        Map<String, Object> v = page.list().get(0);
        assertEquals("7", v.get("id"));
        assertEquals("BUYER", v.get("role"));
        assertEquals("ORDER_CREATED", v.get("type"));
        assertEquals("O1", v.get("bizNo"));
        assertEquals(false, v.get("read"));
        assertEquals(NOW, v.get("createdAt"));

        assertThrows(BadRequestException.class, () -> service.list(1L, 0, 20));
        assertThrows(BadRequestException.class, () -> service.list(1L, 1, 101));
    }

    @Test
    void unreadCountReturnsWrappedCount() {
        MessageRepository repo = mock(MessageRepository.class);
        MessageService service = new MessageService(repo);
        when(repo.countByUserIdAndReadFlagFalse(1L)).thenReturn(3L);
        assertEquals(3L, service.unreadCount(1L).get("count"));
    }

    @Test
    void markReadRejectsMalformedIdAndSkipsAlreadyRead() {
        MessageRepository repo = mock(MessageRepository.class);
        MessageService service = new MessageService(repo);
        assertThrows(BadRequestException.class, () -> service.markRead(1L, "abc"));
        assertThrows(BadRequestException.class, () -> service.markRead(1L, null));

        Message read = message(8L, true);
        when(repo.findById(8L)).thenReturn(java.util.Optional.of(read));
        service.markRead(1L, "8");
        verify(repo, never()).save(any(Message.class));
    }
}
