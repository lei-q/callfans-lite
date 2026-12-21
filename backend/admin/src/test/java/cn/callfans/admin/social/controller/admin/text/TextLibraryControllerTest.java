package cn.callfans.admin.social.controller.admin.text;

import cn.callfans.commons.exception.BusinessException;
import cn.callfans.social.api.config.api.dto.text.TextLibBatchUpdDTO;
import cn.callfans.social.api.config.api.dto.text.TextLibUpdDTO;
import cn.callfans.social.api.config.api.entities.TextLibrary;
import cn.callfans.social.api.config.api.repository.TextLibraryRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.support.StaticMessageSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TextLibraryControllerTest {
    private final TextLibraryController controller = new TextLibraryController();
    private final TextLibraryRepository repository = mock(TextLibraryRepository.class);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(controller, "textRepository", repository);
        controller.messageSource = new StaticMessageSource();
    }

    @Test
    void rejectsNewRowWithOnlyWhitespaceAndGroup() {
        TextLibUpdDTO row = new TextLibUpdDTO();
        row.setMainText(" \t\u3000");
        row.setSuiteName("Group");

        assertThrows(BusinessException.class, () -> controller.update(row));
        verifyNoInteractions(repository);
    }

    @Test
    void acceptsRowsWithTextMediaOrAigc() {
        TextLibUpdDTO text = new TextLibUpdDTO();
        text.setTitle("Title");
        TextLibUpdDTO media = new TextLibUpdDTO();
        media.setTaskRef("image.png");
        TextLibUpdDTO aigc = new TextLibUpdDTO();
        aigc.setAigcId("42");
        TextLibUpdDTO edit = new TextLibUpdDTO();
        edit.setTextId("123");
        edit.setCoverText("Updated cover");

        List.of(text, media, aigc, edit).forEach(controller::update);

        List.of(text, media, aigc, edit).forEach(row -> verify(repository).addOrUpdateTextLibrary(row));
    }

    @Test
    void rejectsAnEditThatWouldClearAllContent() {
        TextLibUpdDTO edit = new TextLibUpdDTO();
        edit.setTextId("123");
        edit.setTitle("  ");
        TextLibrary existing = new TextLibrary();
        existing.setTitle("Only text");
        when(repository.getById("123")).thenReturn(existing);

        assertThrows(BusinessException.class, () -> controller.update(edit));
        verify(repository, never()).addOrUpdateTextLibrary(edit);
    }

    @Test
    void acceptsAnEditThatRetainsExistingAigcComponents() {
        TextLibUpdDTO edit = new TextLibUpdDTO();
        edit.setTextId("123");
        TextLibrary existing = new TextLibrary();
        existing.setComponentParam(List.of(Map.of("name", "prompt")));
        when(repository.getById("123")).thenReturn(existing);

        controller.update(edit);

        verify(repository).addOrUpdateTextLibrary(edit);
    }

    @Test
    void validatesEntireBatchBeforeWriting() {
        TextLibUpdDTO validRow = new TextLibUpdDTO();
        validRow.setTitle("Title");
        TextLibBatchUpdDTO batch = new TextLibBatchUpdDTO();
        batch.setBatchDtos(List.of(validRow, new TextLibUpdDTO()));

        assertThrows(BusinessException.class, () -> controller.batchUpdate(batch));
        verifyNoInteractions(repository);
    }
}
