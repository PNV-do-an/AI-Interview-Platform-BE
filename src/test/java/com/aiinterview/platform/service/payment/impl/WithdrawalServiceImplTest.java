package com.aiinterview.platform.service.payment.impl;

import com.aiinterview.platform.common.exception.BadRequestException;
import com.aiinterview.platform.model.entity.User;
import com.aiinterview.platform.model.entity.Withdrawal;
import com.aiinterview.platform.model.enums.WithdrawalStatus;
import com.aiinterview.platform.model.repository.WithdrawalRepository;
import com.aiinterview.platform.service.payment.WalletService;
import org.junit.jupiter.api.Test;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class WithdrawalServiceImplTest {
    private final WithdrawalRepository repository = mock(WithdrawalRepository.class);
    private final WalletService wallet = mock(WalletService.class);
    private final WithdrawalServiceImpl service = new WithdrawalServiceImpl(repository, wallet);

    @Test
    void approveThenReject_doesNotRefundPaidWithdrawal() {
        Withdrawal withdrawal = Withdrawal.builder().id(1L).amount(50000L).build();
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(withdrawal));
        service.approve(1L, "approved");
        assertThat(withdrawal.getStatus()).isEqualTo(WithdrawalStatus.PAID);
        assertThatThrownBy(() -> service.reject(1L, "reject"))
                .isInstanceOf(BadRequestException.class);
        verifyNoInteractions(wallet);
        verify(repository, never()).findById(anyLong());
    }

    @Test
    void rejectThenApprove_onlyRefundsOnce() {
        User mentor = User.builder().id(2L).build();
        Withdrawal withdrawal = Withdrawal.builder().id(1L).mentor(mentor).amount(50000L).build();
        when(repository.findByIdForUpdate(1L)).thenReturn(Optional.of(withdrawal));
        service.reject(1L, "rejected");
        assertThat(withdrawal.getStatus()).isEqualTo(WithdrawalStatus.REJECTED);
        assertThatThrownBy(() -> service.approve(1L, "approve")).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.reject(1L, "again")).isInstanceOf(BadRequestException.class);
        verify(wallet).creditAvailable(mentor, 55000L, "WITHDRAWAL_REVERSAL", "WITHDRAWAL", 1L,
                "WD-REV-1", "Hoan tien rut bi tu choi");
        verifyNoMoreInteractions(wallet);
    }
}
