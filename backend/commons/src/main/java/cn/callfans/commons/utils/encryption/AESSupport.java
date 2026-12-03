package cn.callfans.commons.utils.encryption;

import cn.callfans.commons.constants.GlobalConstant;
import cn.callfans.commons.enums.EncryptedModel;
import org.apache.commons.codec.binary.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import java.security.NoSuchAlgorithmException;

public class AESSupport {

    /**
     * 生成AES秘钥
     *
     * @param bitLength
     * @return
     * @throws NoSuchAlgorithmException
     */
    public static String generateAESKey(int bitLength) {
        if (bitLength == GlobalConstant.AES_KEY_128_BIT)
            return RandomNumUtil.generateRandomNum(16);
        else if (bitLength == GlobalConstant.AES_KEY_192_BITS)
            return RandomNumUtil.generateRandomNum(24);
        else if (bitLength == GlobalConstant.AES_KEY_256_BIT)
            return RandomNumUtil.generateRandomNum(32);
        return null;
    }


    /**
     * AES加密
     *
     * @param data 加密数据
     * @param key  加密密钥
     * @return 返回Base64编码后的字符串
     */
    public static String encrypt(String data, String key) {
        try {
            //byte[] byteKey = Hex.decodeHex(key.toCharArray());
            byte[] byteKey = key.getBytes();
            byte[] byteData = data.getBytes("UTF-8");
            System.out.println("byteData=" + new String(byteData, "utf-8"));
            SecretKeySpec keySpec = new SecretKeySpec(byteKey, EncryptedModel.AES.getModeName());
            Cipher cipher = Cipher.getInstance(EncryptedModel.AES_CIPHER_ALGORITHM.getModeName());
            cipher.init(Cipher.ENCRYPT_MODE, keySpec);
            byte[] result = cipher.doFinal(byteData);
            return Base64.encodeBase64String(result);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }


    /**
     * AES解密
     *
     * @param data 需要解密的数据
     * @param key  解密密钥
     * @return
     */
    public static String decrypt(String data, String key) {
        try {
            //Base64做编码
            // byte[] byteKey = Hex.decodeHex(key.toCharArray());
            byte[] byteKey = key.getBytes();
            byte[] byteData = Base64.decodeBase64(data);
            SecretKeySpec keySpec = new SecretKeySpec(byteKey, EncryptedModel.AES.getModeName());
            Cipher cipher = Cipher.getInstance(EncryptedModel.AES_CIPHER_ALGORITHM.getModeName());
            cipher.init(Cipher.DECRYPT_MODE, keySpec);
            byte[] result = cipher.doFinal(byteData);
            return new String(result);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    public static void main(String[] args) throws NoSuchAlgorithmException {

        /**
         String key = "a208545d1061f9f0"; // 生产 ： 52a73d2dd1850aa5
         String data = "{\"code\":\"0\",\"data\":{\"address\":\"广东省****20楼2号\",\"commissionRate\":\"40.0000\",\"companyName\":\"深圳市****有限公司\",\"contractNo\":\"20180101006666\",\"creditorNo\":\"ZQ201803202018444761693\",\"creditorRightsNo\":\"BFQB20171211000006\",\"debtorCity\":\"深圳市\",\"debtorProvince\":\"广东\",\"entrustEndTime\":\"2018/03/20\",\"entrustStartTime\":\"2018/03/29\",\"gender\":\"男\",\"id\":564488926430230016,\"identity\":\"510000********8000\",\"identityAddress\":\"湖南省****5楼503\",\"mobile\":\"152****8888\",\"name\":\"周*沐\",\"repaymentTime\":\"2018/03/29\",\"resourcesList\":[],\"state\":{\"amount\":\"\",\"commission\":\"\",\"holding\":0,\"remainTime\":0,\"status\":4},\"totalAmount\":\"22.00\",\"workplace\":\"深圳市****有限公司\",\"workplaceAddress\":\"广东省深圳市****有限公司\",\"workplacePhone\":\"075****8888\"},\"msg\":\"成功\",\"serverTime\":1523191430840}";
         String encryptStr = encrypt(data, key);
         System.out.println(encryptStr);

         String encryptData = "L7yrDthEoteLLwH+DEh8aAsy5/g6Chu80aZ25+I4IMbxPFk6XmRTcyVsFTf9y98RNTgBfmB/dO0XhKQPsaA2NqaD/abREvEnh2iwyuKLJJ0OFkGm2ZG1Z+Fa8JcCK4QSHAPbVsiXrnqz3ABwjE+DwRdan5mQK3qFi00GrDIuHjn7+G6pmkhdqKhpgH0O/PJUGF8zeqFJIDnTz6H5rx8v1vHgwncUrXSxYRm05w7cnz+yVYsS19/1sbF+CllBwy3IbdKc2XZP0bRUAoQwda+YBj+DwyNplfNUMxUuEoDuhiGpXfJyezir7aeCYiQE4G9hsLqQJI/8zDCSfC43x3ovI8/AR8Rlu7Nix+KH486/HbfMd4tsbaiqbJeAs3MUcE9fGqwkAN3X2ucMTjOTK/kdi2EpZBpbGa/eA2LtxtRFvJDHNOJfye9fvWkTrQE88B0IYb9zXMres52yP01/WIfAdeZirHZyUQ1HzT6YOg0IpbNq5lECp5SOj6BzuFVwfnb0EJrAh+h8QC5N+h55kHvKUSNOH1sxQJXPlHOt3ZP+1rPhPJa4iwnu+XyWpCSVt4ox9A215Ze0HuxNDVC7dR3FSc3sZoYepBdy371xX813eecdzsOBOBH7piAF3JFZ6L0i2pXeFwePARz1fk1hd4jDkOXAlCWx9LsiaLjLJed2XxhBIE4NYSen24AoNDMjMINKPCRRS1p8lrYEroXlcGqKN7tq5I+YGUe3ZG0LdePumJMENifOcEL+f+NsersW7CC3n2FXTvd/SkS5x5gvuMQ4Lk5oFU4B/Ljr0f15AND5mDsmjaUBe75I5snqHwB5ZDuUOtg8oxnyAC9IsZnXGykXsIhrJPgPQxPg+fxYq0v8UfWheEgVFuufZjrEBf8R7rs6q+TkX0GUm8KCL9kss5LoM3tOq0qLlQJPzb6FyDNW6I7cNZzZmCeG0/Iqt07UDB9HpY0QF1MBDB1pO2wNT457HlqEVs2roXPsdjHI8Bd7noiPRfpmHJ/TcE5haVMI0/stmwWz0sJAJ6Wpr7iVaz0LIDMmC2ol+bm2PiJ+/d9Hnvz1xy4dLGM8AZTDoKzzuZs7UiqvfwMXBohom2qFwcSli6NzrQBQgMaOtlLTOg6Matthl/mEe2YnIrv2JT/Hoq/3CHt2nGP2yoEBydxcfxf8YFLx+wvdR4gG4rAoirjRFpHUxt4Qk4Cqv3+z/VzgviPD08ks2iahMB4DsTn+8+6q3E2rsi5icUmrFKih+rSNBRWeVuozt6rRAoeRQCnIWiDmFgp+nogw05JlVX+0zKeLoXUpBd0StLflnlyruqs2k7pnav31pP8chqYQ5VTzsyXUnTAd5ok5uoJ0/gr1uSbyRBt03yHu2waPiW3Gj5zLPXZae0HSx+9sx/W88RB5vPI4S9xrpl4Q+3hDEtfX0uvMwWxzmC3odyUm9p9gEmNTdM1ikRF1UaOaII71RBQ+KilVugmDTvfM02FywBH9JKKskg==";

         System.out.println(":::::====>>>" + decrypt(encryptStr, key));

         **/



//        String key = generateAESKey(GlobalConstant.AES_KEY_128_BIT);
        String encryptStr = encrypt("iot12345", "d32365a1e9dd2038");
        System.out.println(encryptStr);
        System.out.println(encryptStr);
        System.out.println(decrypt(encryptStr, "d32365a1e9dd2038"));

//        String key = "a208545d1061f9f0";
//        String data = "yang20120802";
//        String encryptStr = encrypt(data, key);
//
//        System.out.println("encryptStr: " + encryptStr);
//
//        System.out.println(">>>>>>>>>>> " + decrypt(encryptStr, key));


    }
}
