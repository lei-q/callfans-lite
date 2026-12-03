package cn.callfans.social.api.config.server.listener.excel.converter;

import com.alibaba.excel.converters.Converter;
import com.alibaba.excel.enums.CellDataTypeEnum;
import com.alibaba.excel.metadata.GlobalConfiguration;
import com.alibaba.excel.metadata.data.ReadCellData;
import com.alibaba.excel.metadata.data.WriteCellData;
import com.alibaba.excel.metadata.property.ExcelContentProperty;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

public class LocalDateTimeConverter implements Converter<LocalDateTime> {

    private static final List<DateTimeFormatter> FORMATTERS = new ArrayList<>();

    static {
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy/MM/d H:mm:ss"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy/M/d H:mm"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy/MM/dd H:mm"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("M/d/yy H:mm:ss"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("M/d/yyyy H:mm:ss"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-M-d H:mm:ss"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy/M/d H:mm:ss"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("M/d/yy"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("M/d/yyyy"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy-M-d"));
        FORMATTERS.add(DateTimeFormatter.ofPattern("yyyy/M/d"));
    }

    @Override
    public Class<LocalDateTime> supportJavaTypeKey() {
        return LocalDateTime.class;
    }

    @Override
    public CellDataTypeEnum supportExcelTypeKey() {
        return null;
    }

    @Override
    public LocalDateTime convertToJavaData(ReadCellData<?> cellData, ExcelContentProperty contentProperty,
                                            GlobalConfiguration globalConfiguration) {
        if (cellData.getType() == CellDataTypeEnum.NUMBER) {
            BigDecimal numberValue = cellData.getNumberValue();
            if (numberValue == null) {
                return null;
            }
            double excelSerial = numberValue.doubleValue();
            return fromExcelSerialNumber(excelSerial);
        }
        String cellValue = cellData.getStringValue();
        if (cellValue == null || cellValue.isBlank()) {
            return null;
        }
        cellValue = cellValue.trim();
        for (DateTimeFormatter formatter : FORMATTERS) {
            try {
                return LocalDateTime.parse(cellValue, formatter);
            } catch (DateTimeParseException ignored) {
            }
        }
        throw new RuntimeException("无法解析日期: " + cellValue);
    }

    @Override
    public WriteCellData<?> convertToExcelData(LocalDateTime value, ExcelContentProperty contentProperty,
                                                GlobalConfiguration globalConfiguration) {
        return new WriteCellData<>(value.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
    }

    private static LocalDateTime fromExcelSerialNumber(double serial) {
        long days = (long) serial;
        double fraction = serial - days;
        if (days < 1) {
            return LocalDateTime.of(LocalDate.of(1900, 1, 0), LocalTime.MIN)
                    .plusDays(days)
                    .plusSeconds((long) (fraction * 86400));
        }
        LocalDate date = LocalDate.of(1900, 1, 1)
                .plusDays(days - 2);
        int totalSeconds = (int) Math.round(fraction * 86400);
        int hours = totalSeconds / 3600;
        int minutes = (totalSeconds % 3600) / 60;
        int seconds = totalSeconds % 60;
        return LocalDateTime.of(date, LocalTime.of(hours, minutes, seconds));
    }
}
