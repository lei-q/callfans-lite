package cn.callfans.mobile.api.enums;

import lombok.Data;
import lombok.Getter;

/**
 * @描述：
 * @創建人： Harman/Kardon
 * @創建時間：2025年12月23日 14:53
 * @Copyright (c) SH-GUYUAN-版權所有
 */
@Getter
public enum NetEnum {

    CHINA_MOBILE(
            new String[]{"00", "02", "07"},
            Con.CHINA_P,
            Con.CHINA_CODE,
            Con.CHINA_MCC,
            Con.ISSUER),
    CHINA_UNICOM(
            new String[]{"01", "06", "09"},
            Con.CHINA_P,
            Con.CHINA_CODE, Con.CHINA_MCC, Con.ISSUER),
    CHINA_TELECOM(
            new String[]{"03", "05", "11"},
            Con.CHINA_P,
            Con.CHINA_CODE,
            Con.CHINA_MCC,
            Con.ISSUER),

    VERIZON(new String[]{"004", "010", "012", "013"},
            Con.US_P,  Con.US_CODE, Con.US_MCC, Con.ISSUER),

    ATT(new String[]{"030", "070", "150", "170", "280", "380", "410", "560", "680"},
            Con.US_P,  Con.US_CODE, Con.US_MCC, Con.ISSUER),

    T_MOBILE(new String[]{"260", "310", "660", "800"},
            Con.US_P,  Con.US_CODE, Con.US_MCC, Con.ISSUER),

    SPRINT(new String[]{"012", "120", "260", "490", "800"},
            Con.US_P,  Con.US_CODE, Con.US_MCC, Con.ISSUER),

    EE(new String[]{"004", "010", "012", "013"},
            Con.UK_P, Con.UK_CODE, Con.UK_MCC, Con.ISSUER),

    VODAFONE_UK(new String[]{"004", "010", "012", "013"},
            Con.UK_P,Con.UK_CODE, Con.UK_MCC, Con.ISSUER),

    THREE_UK(new String[]{"004", "010", "012", "013"},
            Con.UK_P,Con.UK_CODE, Con.UK_MCC, Con.ISSUER),

    O2_UK(new String[]{"004", "010", "012", "013"},
            Con.UK_P,Con.UK_CODE, Con.UK_MCC, Con.ISSUER),

    NTT_DOCOMO(new String[]{"004", "010", "012", "013"},
            Con.JP_P, Con.JP_CODE, Con.JP_MCC, Con.ISSUER),

    KDDI(new String[]{"004", "010", "012", "013"},
            Con.JP_P, Con.JP_CODE, Con.JP_MCC, Con.ISSUER),

    SOFTBANK(new String[]{"004", "010", "012", "013"},
            Con.JP_P, Con.JP_CODE, Con.JP_MCC, Con.ISSUER),

    // 墨西哥
    TELCEL(new String[]{"020", "030"}, Con.MX_P, Con.MX_CODE, Con.MX_MCC, Con.MX_ISSUER),
    AT_T_MEXICO(new String[]{"050", "070", "090"}, Con.MX_P, Con.MX_CODE, Con.MX_MCC, Con.MX_ISSUER),
    MOVISTAR(new String[]{"010", "040"}, Con.MX_P, Con.MX_CODE, Con.MX_MCC, Con.MX_ISSUER),

    // 印度尼西亚
    TELKOMSEL(new String[]{"01", "02", "03"}, Con.RI_P, Con.RI_CODE, Con.RI_MCC, Con.RI_ISSUER),
    INDOSAT(new String[]{"04", "05", "06"}, Con.RI_P, Con.RI_CODE, Con.RI_MCC, Con.RI_ISSUER),
    XL_AXIATA(new String[]{"07", "08", "09"}, Con.RI_P, Con.RI_CODE, Con.RI_MCC, Con.RI_ISSUER),
    TRI_INDONESIA(new String[]{"10", "11", "12"}, Con.RI_P, Con.RI_CODE, Con.RI_MCC, Con.RI_ISSUER),
    SMARTFREN(new String[]{"13", "14", "15"}, Con.RI_P, Con.RI_CODE, Con.RI_MCC, Con.RI_ISSUER),

    // 印度
    JIO(new String[]{"01", "02", "03", "04", "05", "06", "07", "08", "09", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47", "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "59", "60", "61", "62", "63", "64", "65", "66", "67", "68", "69", "70", "71", "72", "73", "74", "75", "76", "77", "78", "79", "80", "81", "82", "83", "84", "85", "86", "87", "88", "89", "90", "91", "92", "93", "94", "95", "96", "97", "98", "99"},
            Con.IN_P, Con.IN_CODE, Con.IN_MCC, Con.IN_ISSUER),
    AIRTEL(new String[]{"01", "02", "03", "04", "05", "06", "07", "08", "09", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47", "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "59", "60", "61", "62", "63", "64", "65", "66", "67", "68", "69", "70", "71", "72", "73", "74", "75", "76", "77", "78", "79", "80", "81", "82", "83", "84", "85", "86", "87", "88", "89", "90"},
    Con.IN_P, Con.IN_CODE, Con.IN_MCC, Con.IN_ISSUER),
    VODAFONE_IDEA(new String[]{"01", "02", "03", "04", "05", "06", "07", "08", "09", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47", "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "59", "60", "61", "62", "63", "64", "65", "66", "67", "68", "69", "70", "71", "72", "73", "74", "75", "76", "77", "78", "79", "80", "81", "82", "83", "84", "85", "86", "87", "88", "89"},
    Con.IN_P, Con.IN_CODE, Con.IN_MCC, Con.IN_ISSUER),
    BSNL(new String[]{"01", "02", "03", "04", "05", "06", "07", "08", "09", "10", "11", "12", "13", "14", "15", "16", "17", "18", "19", "20", "21", "22", "23", "24", "25", "26", "27", "28", "29", "30", "31", "32", "33", "34", "35", "36", "37", "38", "39", "40", "41", "42", "43", "44", "45", "46", "47", "48", "49", "50", "51", "52", "53", "54", "55", "56", "57", "58", "59", "60", "61", "62", "63", "64", "65", "66", "67", "68", "69", "70", "71", "72", "73", "74", "75", "76", "77", "78", "79", "80", "81", "82", "83", "84", "85", "86", "87", "88"},
            Con.IN_P, Con.IN_CODE, Con.IN_MCC, Con.IN_ISSUER),
    ;


    NetEnum(String[] mnc, String[] phone_prefix, String country_code, String mcc, String issuer_id) {

        this.mnc = mnc;
        this.phone_prefix = phone_prefix;
        this.country_code = country_code;
        this.mcc = mcc;
        this.issuer_id = issuer_id;
    }

    private String country;

    private String[] mnc;

    private String[] phone_prefix;

    private String country_code;

    private String mcc;

    private String issuer_id;

    public static class Con {

        public static String[] CHINA_P = new String[]{"139", "138", "137", "136", "135", "134", "159", "158", "157", "152", "151", "150", "188", "187", "184", "183", "182", "178", "172", "170", "165", "157", "147", "144"} ;
        public static String CHINA_CODE = "86";
        public static String CHINA_MCC = "460";
        public static String ISSUER = "8986";


        public static String[] US_P = new String[]{
                "201", "202", "203", "205", "206", "207", "208", "209", "210", "212", "213", "214",
                "215", "216", "217", "218", "219", "224", "225", "228", "229", "231", "234", "239",
                "248", "251", "252", "253", "254", "256", "260", "262", "267", "269", "270", "272",
                "276", "281", "283", "301", "302", "303", "304", "305", "307", "308", "309", "310"} ;
        public static String US_CODE = "1";
        public static String US_MCC = "310";

        public static String[] UK_P = new String[]{"7", "8", "9"} ;
        public static String UK_CODE = "44";
        public static String UK_MCC = "234";

        public static String[] JP_P = new String[]{"8", "9"} ;
        public static String JP_CODE = "81";
        public static String JP_MCC = "440";

        /**
         * 墨西哥运营商
         */
        public static String[] MX_P = new String[]{"1", "2", "3", "4", "5", "6", "7", "8", "9"} ;
        public static String MX_CODE = "52";
        public static String MX_MCC = "334";
        public static String MX_ISSUER = "8952";
        /**
         * 印度尼西亚
         */
        public static String[] RI_P = new String[]{"8","8"} ;
        public static String RI_CODE = "62";
        public static String RI_MCC = "510";
        public static String RI_ISSUER = "8962";
        /**
         * 印度
         */
        public static String[] IN_P = new String[]{"6", "7", "8", "9"} ;
        public static String IN_CODE = "91";
        public static String IN_MCC = "404";
        public static String IN_ISSUER = "8991";
    }
}
