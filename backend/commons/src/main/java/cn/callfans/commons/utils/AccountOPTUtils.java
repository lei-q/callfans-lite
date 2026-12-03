package cn.callfans.commons.utils;

import com.bastiaanjansen.otp.TOTPGenerator;

/**
 * @描述：获取生成和验证一次性密码（OTP
 * @創建人： Harman/Kardon
 * @創建時間：2025年02月25日 15:07
 * @Copyright (c) SH-GUYUAN-版權所有
 */
public class AccountOPTUtils {

    public static String getOTPSecret(String secret) {
//        String secret = "56AMBWS6TXLSWZTTQ562VGTDBYPYC4S5";
        TOTPGenerator totpGenerator = new TOTPGenerator.Builder(secret).build();
        return totpGenerator.now();
    }

//    public static void main(String[] args) {
//        System.out.println(getOTPSecret("56AMBWS6TXLSWZTTQ562VGTDBYPYC4S5"));
//    }
}
