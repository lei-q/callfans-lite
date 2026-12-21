package cn.callfans.admin.social.controller.admin.account;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.account.AccountUpdateDTO;
import cn.callfans.social.api.config.api.repository.AccountRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class AccountEmailValidationTest {
    private final AccountController controller = new AccountController();
    private final AccountRepository repository = mock(AccountRepository.class);

    @BeforeEach
    void setUp() {
        StaticMessageSource messages = new StaticMessageSource();
        messages.addMessage("user.email.not.valid", Locale.getDefault(), "Invalid email format");
        ReflectionTestUtils.setField(controller, "messageSource", messages);
        ReflectionTestUtils.setField(controller, "accountRepository", repository);
    }

    @Test
    void rejectsInvalidPrimaryAndVerificationAddressesBeforeSaving() {
        AccountUpdateDTO account = new AccountUpdateDTO();
        account.setEmailAddr("0");
        assertThrows(BusinessException.class, () -> controller.update(account));

        account.setEmailAddr("account@example.com");
        account.setSafeEmailAddr("0");
        assertThrows(BusinessException.class, () -> controller.update(account));
        verifyNoInteractions(repository);
    }

    @Test
    void acceptsValidAddressesAndLeavesOptionalVerificationEmailOptional() {
        AccountUpdateDTO account = new AccountUpdateDTO();
        account.setEmailAddr("account@example.com");

        controller.update(account);

        verify(repository).addOrUpdateAccount(account);
    }
}
