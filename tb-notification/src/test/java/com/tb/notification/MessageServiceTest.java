package com.tb.notification;

import com.tb.common.web.ForbiddenException;
import com.tb.common.web.NotFoundException;
import com.tb.notification.domain.Message;
import com.tb.notification.repository.MessageRepository;
import com.tb.notification.service.MessageService;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MessageServiceTest {
    @Test
    void markReadRejectsOtherUserAndIsIdempotent() {
        MessageRepository repo = mock(MessageRepository.class);
        Message m = new Message();
        m.id = 7L;
        m.userId = 1L;
        m.readFlag = false;
        when(repo.findById(7L)).thenReturn(Optional.of(m));
        MessageService service = new MessageService(repo);
        assertThrows(ForbiddenException.class, () -> service.markRead(2L, "7"));
        service.markRead(1L, "7");
        assertTrue(m.readFlag);
        service.markRead(1L, "7");
        verify(repo, times(1)).save(m);
        assertThrows(NotFoundException.class, () -> service.markRead(1L, "8"));
    }
}
