package com.aiinterview.platform.service.payment.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.common.exception.ResourceNotFoundException;
import com.aiinterview.platform.model.entity.AiCreditLedger;
import com.aiinterview.platform.model.entity.AiCreditPackage;
import com.aiinterview.platform.model.entity.AiCreditUsage;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.common.exception.UseCreditDeprecatedException;
import com.aiinterview.platform.model.enums.AiCreditTxType;
import com.aiinterview.platform.model.repository.AiCreditLedgerRepository;
import com.aiinterview.platform.service.ai.credit.CreditLedgerService;
import com.aiinterview.platform.service.ai.credit.LegacyAiCreditMigrationService;
import com.aiinterview.platform.service.ai.credit.ScopedIdempotencyKey;
import com.aiinterview.platform.model.repository.AiCreditPackageRepository;
import com.aiinterview.platform.model.repository.AiCreditUsageRepository;
import com.aiinterview.platform.service.payment.AiCreditService;
import com.aiinterview.platform.service.payment.WalletService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;

@Service
@RequiredArgsConstructor
public class AiCreditServiceImpl implements AiCreditService {

    private final AiCreditPackageRepository packageRepository;
    private final AiCreditLedgerRepository ledgerRepository;
    private final AiCreditUsageRepository usageRepository;
    private final WalletService walletService;
    private final CreditLedgerService creditLedgerService;
    private final LegacyAiCreditMigrationService legacyMigrationService;

    @Override
    public int getBalance(User user) {
        legacyMigrationService.migrateUser(user);
        return Math.toIntExact(creditLedgerService.getBalanceMicro(user) / 1_000_000L);
    }

    @Override
    public long getBalanceMicro(User user) {
        legacyMigrationService.migrateUser(user);
        return creditLedgerService.getBalanceMicro(user);
    }

    @Override
    @Transactional
    public void purchasePackage(User user, Long packageId) {
        purchasePackage(user, packageId, "purchase-" + packageId + "-" + System.nanoTime());
    }

    @Override
    @Transactional
    public void purchasePackage(User user, Long packageId, String idempotencyKey) {
        if (idempotencyKey == null || idempotencyKey.isBlank() || idempotencyKey.length() > 120) {
            throw new BadRequestException("Idempotency-Key khong hop le");
        }
        if (creditLedgerService.hasPurchase(user, idempotencyKey, packageId)) return;
        AiCreditPackage pkg = packageRepository.findById(packageId)
                .orElseThrow(() -> new ResourceNotFoundException("Khong tim thay goi AI"));
        if (!Boolean.TRUE.equals(pkg.getActive())) throw new BadRequestException("Goi khong con hoat dong");
        int discount = pkg.getDiscountPercent() == null ? 0 : Math.min(pkg.getDiscountPercent(), 5);
        long finalPrice = pkg.getPrice() - (pkg.getPrice() * discount / 100);
        creditLedgerService.ensurePeriod(user);
        walletService.debitAvailable(user, finalPrice, "PACKAGE_PURCHASE", "AI_PACKAGE", pkg.getId(),
                "AI-PKG-" + ScopedIdempotencyKey.forUser("PURCHASE", user.getId(), idempotencyKey),
                "Mua goi AI " + pkg.getName());
        creditLedgerService.addPurchasedCredit(user, pkg.getCredits(), idempotencyKey, pkg.getId());
    }

    @Override
    @Transactional
    public boolean useCredit(User user, String difficulty) {
        throw new UseCreditDeprecatedException();
    }

    @Override
    public int getTodayUsage(User user) {
        return usageRepository.findByUserAndUsageDate(user, LocalDate.now())
                .map(AiCreditUsage::getCount).orElse(0);
    }
}
