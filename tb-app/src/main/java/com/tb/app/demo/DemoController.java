package com.tb.app.demo;

import com.tb.common.web.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/_demo")
@ConditionalOnProperty(name = "tb.demo.enabled", havingValue = "true")
public class DemoController {
    @GetMapping("/ok")
    public ApiResponse<Map<String, Object>> ok() {
        return ApiResponse.ok(Map.of("ok", true));
    }

    @GetMapping("/fail")
    public ApiResponse<Void> fail(@RequestParam("code") int code) {
        switch (code) {
            case 40001 -> throw new BadRequestException("参数错误");
            case 40100 -> throw new UnauthorizedException();
            case 40300 -> throw new ForbiddenException();
            case 40400 -> throw new NotFoundException();
            case 40901 -> throw new StockShortageException();
            case 40902 -> throw new InvalidStateException();
            case 50000 -> throw new SystemException();
            default -> throw new BadRequestException("参数错误");
        }
    }

    @GetMapping("/boom")
    public ApiResponse<Void> boom() {
        throw new IllegalStateException("demo boom");
    }
}
