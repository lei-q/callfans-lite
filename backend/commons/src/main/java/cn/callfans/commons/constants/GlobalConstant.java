package cn.callfans.commons.constants;

public interface GlobalConstant {

    //rsa秘钥长度1024位
    int RSA_KEY_1024_BITS = 1024;

    //rsa秘钥长度2048位
    int RSA_KEY_2048_BITS = 2048;

    int AES_KEY_192_BITS = 192;

    int AES_KEY_128_BIT = 128;

    int AES_KEY_256_BIT = 256;

    String PUBLIC_KEY = "publicKey";

    String PRIVATE_KEY = "privateKey";

    String PKCS_8 = "PKCS8";

    String PKCS_12 = "PKCS12";


    /**
     * 联系欠款人本人
     */
    public static final String CONTACT_DEBTOR_PREFIX = "COLLECTION_CONTACT_DEBTOR";


    /**
     * 联系工作单位
     */
    public static final String CONTACT_COMPANY_PREFIX = "COLLECTION_CONTACT_COMPANY";

    /**
     * 联系欠款人联系人
     */
    public static final String CONTACT_CONTACTS_PREFIX = "COLLECTION_CONTACT_CONTACTS";

    /**
     * redis-Token
     */
    public static final String REDIS_BID = "COLLECTION";

}
