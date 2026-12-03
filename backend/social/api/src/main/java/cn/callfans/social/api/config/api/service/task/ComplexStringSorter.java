package cn.callfans.social.api.config.api.service.task;

import net.sourceforge.pinyin4j.PinyinHelper;
import net.sourceforge.pinyin4j.format.HanyuPinyinCaseType;
import net.sourceforge.pinyin4j.format.HanyuPinyinOutputFormat;
import net.sourceforge.pinyin4j.format.HanyuPinyinToneType;
import net.sourceforge.pinyin4j.format.exception.BadHanyuPinyinOutputFormatCombination;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;


public class ComplexStringSorter {

    // 类型优先级：数字开头(0) > 字母开头(1) > 中文开头(2)
    private static int getStringType(String s) {
        if (s == null || s.isEmpty()) return 2;
        char firstChar = s.charAt(0);
        // 判断数字
        if (Character.isDigit(firstChar)) return 0;
        // 判断中文务必要放放置在判断字母之前
        if (isChinese(firstChar)) return 2;
        // 判断字母
        if (Character.isLetter(firstChar)) return 1;
        return 2;
    }

    // 获取首字符拼音首字母
    private static String getFirstCharPinyin(String s) {
        if (s == null || s.isEmpty()) return "";
        char firstChar = s.charAt(0);
        if (isChinese(firstChar)) {
            HanyuPinyinOutputFormat format = new HanyuPinyinOutputFormat();
            format.setCaseType(HanyuPinyinCaseType.UPPERCASE);
            format.setToneType(HanyuPinyinToneType.WITHOUT_TONE);
            try {
                String[] pinyins = PinyinHelper.toHanyuPinyinStringArray(firstChar, format);
                if (pinyins != null && pinyins.length > 0) {
                    return String.valueOf(pinyins[0].charAt(0));
                }
            } catch (BadHanyuPinyinOutputFormatCombination e) {
                e.printStackTrace();
            }
        }
        return String.valueOf(firstChar).toUpperCase();
    }

    // 判断中文字符
    private static boolean isChinese(char c) {
        Character.UnicodeBlock ub = Character.UnicodeBlock.of(c);
        return ub == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS
                || ub == Character.UnicodeBlock.CJK_COMPATIBILITY_IDEOGRAPHS
                || ub == Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS_EXTENSION_A;
    }

    // 提取数字序列比较逻辑
    private static List<BigInteger> extractNumberSequence(String s) {
        List<BigInteger> numbers = new ArrayList<>();
        StringBuilder numBuffer = new StringBuilder();

        for (char c : s.toCharArray()) {
            if (Character.isDigit(c)) {
                numBuffer.append(c);
            } else {
                if (numBuffer.length() > 0) {
                    numbers.add(new BigInteger(numBuffer.toString()));
                    numBuffer.setLength(0);
                }
            }
        }
        if (numBuffer.length() > 0) {
            numbers.add(new BigInteger(numBuffer.toString()));
        }
        return numbers;
    }

    // 增强版比较器
    public static Comparator<Object> customComparator = (a, b) -> {
        // 1. 类型优先级比较
        int typeCompare = Integer.compare(getStringType(String.valueOf(a)), getStringType(String.valueOf(b)));
        if (typeCompare != 0) return typeCompare;

        // 2. 中文类型首字母拼音比较
        if (getStringType(String.valueOf(a)) == 2) {
            int pinyinCompare = getFirstCharPinyin(String.valueOf(a)).compareTo(getFirstCharPinyin(String.valueOf(b)));
            if (pinyinCompare != 0) return pinyinCompare;
        }

        // 2.1. 英文类型首字母拼音比较
        if (getStringType(String.valueOf(a)) == 1) {
            int digitCompare = convertNonDigitPart(String.valueOf(a)).compareTo(convertNonDigitPart(String.valueOf(b)));
            if (digitCompare != 0) return digitCompare;
        }

        // 3. 数字序列比较
        List<BigInteger> numsA = extractNumberSequence(String.valueOf(a));
        List<BigInteger> numsB = extractNumberSequence(String.valueOf(b));

        int minLength = Math.min(numsA.size(), numsB.size());
        for (int i = 0; i < minLength; i++) {
            int numCompare = numsA.get(i).compareTo(numsB.get(i)); // 修复：使用BigInteger.compareTo()
            if (numCompare != 0) return numCompare;
        }

        // 4. 数字序列长度比较
        if (numsA.size() != numsB.size()) {
            return Integer.compare(numsA.size(), numsB.size());
        }

        // 5. 自然顺序比较
        return convertNonDigitPart(String.valueOf(a)).compareTo(convertNonDigitPart(String.valueOf(b)));
    };

    // 转换非数字部分：中文转首字母 + 字母小写
    private static String convertNonDigitPart(String s) {
        HanyuPinyinOutputFormat format = new HanyuPinyinOutputFormat();
        format.setCaseType(HanyuPinyinCaseType.LOWERCASE);
        format.setToneType(HanyuPinyinToneType.WITHOUT_TONE);

        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (Character.isDigit(c)) continue; // 跳过数字
            if (isChinese(c)) {
                try {
                    String[] pinyin = PinyinHelper.toHanyuPinyinStringArray(c, format);
                    if (pinyin != null) sb.append(pinyin[0].charAt(0));
                } catch (BadHanyuPinyinOutputFormatCombination e) {
                    e.printStackTrace();
                }
            } else if (Character.isLetter(c)) {
                sb.append(Character.toLowerCase(c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static Comparator<Object> customReverseComparator = (a, b) -> {
        // 1. 类型优先级比较
        int typeCompare = Integer.compare(getStringType(String.valueOf(b)), getStringType(String.valueOf(a)));
        if (typeCompare != 0) return typeCompare;

        // 2. 中文类型首字母拼音比较
        if (getStringType(String.valueOf(a)) == 2) {
            int pinyinCompare = getFirstCharPinyin(String.valueOf(b)).compareTo(getFirstCharPinyin(String.valueOf(a)));
            if (pinyinCompare != 0) return pinyinCompare;
        }

        // 2.1. 英文类型首字母拼音比较
        if (getStringType(String.valueOf(a)) == 1) {
            int digitCompare = convertNonDigitPart(String.valueOf(b)).compareTo(convertNonDigitPart(String.valueOf(a)));
            if (digitCompare != 0) return digitCompare;
        }

        // 3. 数字序列比较
        List<BigInteger> numsA = extractNumberSequence(String.valueOf(a));
        List<BigInteger> numsB = extractNumberSequence(String.valueOf(b));

        int minLength = Math.min(numsA.size(), numsB.size());
        for (int i = 0; i < minLength; i++) {
            int numCompare = numsB.get(i).compareTo(numsA.get(i)); // 修复：使用BigInteger.compareTo()
            if (numCompare != 0) return numCompare;
        }

        // 4. 数字序列长度比较
        if (numsA.size() != numsB.size()) {
            return Integer.compare(numsB.size(), numsA.size());
        }

        // 5. 自然顺序比较
        return convertNonDigitPart(String.valueOf(b)).compareTo(convertNonDigitPart(String.valueOf(a)));
    };

    // 测试验证 "10我是红红.mp4", "abc12_10.mp4", "10我是明明.mp4", "abd1_22.mp4"  "川普锐评24_1.mp4", "川普锐评7_1.mp4", "川普锐评6_1.mp4 ", "川普锐评23_1.mp4"
    public static void main(String[] args) {
        List<String> input = Arrays.asList(
                "abd1_22.mp4", "abc12_10.mp4", "10我是明明.mp4", "10我是红红.mp4","6.mp4","4.mp4","1_13.mp4"
//               "abd1__*22.mp4", "abc12_10.mp4", "a埃斯", "a埃对", "a埃和", "10我是明明.mp4", "abd1_22.mp4", "10我是红红.mp4", "我是大兵12", "我是大兵6", "我是大兵3", "a12", "a6", "a3","abd1__22.mp4"
        );

        List<String> output = input.stream()
                .sorted(customComparator)
                .map(s -> s.replace(" ", ""))
                .collect(Collectors.toList());

        System.out.println("输入数组: " + input);
        System.out.println("增强排序: " + output);

    }
}