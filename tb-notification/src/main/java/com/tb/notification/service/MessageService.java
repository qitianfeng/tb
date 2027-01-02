package com.tb.notification.service;

import com.tb.common.web.ForbiddenException;
import com.tb.common.web.NotFoundException;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import com.tb.notification.domain.Message;
import com.tb.notification.repository.MessageRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class MessageService {
    private final MessageRepository messageRepository;

    public MessageService(MessageRepository messageRepository) {
        this.messageRepository = messageRepository;
    }

    public PageResult<Map<String, Object>> list(long userId, int page, int size) {
        PageValidator.validate(page, size);
        PageRequest pr = PageRequest.of(page - 1, size, Sort.by(Sort.Direction.DESC, "createdAt", "id"));
        Page<Message> result = messageRepository.findByUserId(userId, pr);
        List<Map<String, Object>> list = new ArrayList<>();
        for (Message m : result.getContent()) {
            Map<String, Object> v = new LinkedHashMap<>();
            v.put("id", Long.toString(m.id));
            v.put("role", m.role);
            v.put("type", m.type);
            v.put("title", m.title);
            v.put("content", m.content);
            v.put("bizType", m.bizType);
            v.put("bizNo", m.bizNo);
            v.put("read", Boolean.TRUE.equals(m.readFlag));
            v.put("createdAt", m.createdAt);
            list.add(v);
        }
        return PageResult.of(list, result.getTotalElements(), page, size);
    }

    public Map<String, Object> unreadCount(long userId) {
        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("count", messageRepository.countByUserIdAndReadFlagFalse(userId));
        return resp;
    }

    @Transactional
    public void markRead(long userId, String idText) {
        long id;
        try {
            id = Long.parseLong(idText);
        } catch (Exception e) {
            throw new com.tb.common.web.BadRequestException("消息ID格式不正确");
        }
        Message m = messageRepository.findById(id).orElseThrow(() -> new NotFoundException("消息不存在"));
        if (!m.userId.equals(userId)) throw new ForbiddenException("无权操作该消息");
        if (!Boolean.TRUE.equals(m.readFlag)) {
            m.readFlag = true;
            messageRepository.save(m);
        }
    }
}
