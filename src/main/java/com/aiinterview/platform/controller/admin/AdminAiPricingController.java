package com.aiinterview.platform.controller.admin;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.response.ApiResponse;
import com.aiinterview.platform.model.entity.AiPrice;
import com.aiinterview.platform.model.repository.AiPriceRepository;
import com.aiinterview.platform.service.ai.credit.AiPricingService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/admin/ai-pricing")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
public class AdminAiPricingController {

    private static final List<String> UNITS = List.of("TEXT_INPUT", "TEXT_OUTPUT", "AUDIO_SECOND", "FIXED_REQUEST");

    private final AiPriceRepository priceRepository;
    private final AiPricingService pricingService;

    @GetMapping
    public ResponseEntity<ApiResponse<List<AiPrice>>> list(
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) String model,
            @RequestParam(required = false) String unit) {
        List<AiPrice> prices = priceRepository.findAll().stream()
                .filter(p -> provider == null || provider.equalsIgnoreCase(p.getProvider()))
                .filter(p -> model == null || model.equalsIgnoreCase(p.getModel()))
                .filter(p -> unit == null || unit.equalsIgnoreCase(p.getUnit()))
                .toList();
        return ResponseEntity.ok(ApiResponse.success(prices));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AiPrice>> create(@RequestBody Map<String, Object> body) {
        AiPrice price = fromBody(body, new AiPrice());
        AiPrice saved = priceRepository.save(price);
        pricingService.clearCache();
        return ResponseEntity.ok(ApiResponse.success("Đã tạo giá AI", saved));
    }

    @PutMapping("/{id}")
    public ResponseEntity<ApiResponse<AiPrice>> update(@PathVariable Long id,
                                                        @RequestBody Map<String, Object> body) {
        AiPrice price = priceRepository.findById(id)
                .orElseThrow(() -> new BadRequestException("Không tìm thấy dòng giá AI"));
        fromBody(body, price);
        pricingService.clearCache();
        return ResponseEntity.ok(ApiResponse.success("Đã cập nhật giá AI", priceRepository.save(price)));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<ApiResponse<Void>> delete(@PathVariable Long id) {
        if (!priceRepository.existsById(id)) {
            throw new BadRequestException("Không tìm thấy dòng giá AI");
        }
        priceRepository.deleteById(id);
        pricingService.clearCache();
        return ResponseEntity.ok(ApiResponse.success("Đã xóa giá AI", null));
    }

    private AiPrice fromBody(Map<String, Object> body, AiPrice price) {
        String provider = text(body, "provider");
        String model = text(body, "model");
        String unit = text(body, "unit");
        if (provider.isBlank() || model.isBlank() || !UNITS.contains(unit)) {
            throw new BadRequestException("provider, model và unit hợp lệ là bắt buộc");
        }
        long micro;
        try {
            micro = Long.parseLong(String.valueOf(body.get("priceMicroPerUnit")));
        } catch (RuntimeException e) {
            throw new BadRequestException("priceMicroPerUnit phải là số nguyên không âm");
        }
        if (micro < 0) throw new BadRequestException("priceMicroPerUnit không được âm");
        Instant effectiveFrom;
        try {
            effectiveFrom = Instant.parse(text(body, "effectiveFrom"));
        } catch (RuntimeException e) {
            throw new BadRequestException("effectiveFrom phải là ISO-8601 timestamp");
        }
        price.setProvider(provider.trim());
        price.setModel(model.trim());
        price.setUnit(unit);
        price.setPriceMicroPerUnit(micro);
        String providerPrice = text(body, "providerPriceUsdPerMillion");
        if (!providerPrice.isBlank()) {
            try {
                BigDecimal parsed = new BigDecimal(providerPrice);
                if (parsed.signum() < 0) throw new NumberFormatException();
                price.setProviderPriceUsdPerMillion(parsed);
            } catch (RuntimeException e) {
                throw new BadRequestException("providerPriceUsdPerMillion phải là số không âm");
            }
        } else {
            price.setProviderPriceUsdPerMillion(null);
        }
        String currency = text(body, "currency");
        if (currency.isBlank()) currency = "USD";
        if (!currency.matches("[A-Za-z]{3}")) {
            throw new BadRequestException("currency phải gồm 3 ký tự chữ");
        }
        price.setCurrency(currency.toUpperCase());
        price.setPricingSource(nullableText(body, "pricingSource"));
        price.setPricingNotes(nullableText(body, "pricingNotes"));
        price.setEffectiveFrom(effectiveFrom);
        return price;
    }

    private String text(Map<String, Object> body, String key) {
        Object value = body.get(key);
        return value == null ? "" : String.valueOf(value).trim();
    }

    private String nullableText(Map<String, Object> body, String key) {
        String value = text(body, key);
        return value.isBlank() ? null : value;
    }
}
