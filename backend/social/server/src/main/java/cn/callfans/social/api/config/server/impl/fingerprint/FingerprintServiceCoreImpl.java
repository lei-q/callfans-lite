package cn.callfans.social.api.config.server.impl.fingerprint;

import cn.callfans.social.api.config.api.service.fingerprint.FingerprintCoreService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import cn.callfans.commons.config.DB;
import com.baomidou.dynamic.datasource.annotation.DS;

import javax.crypto.spec.SecretKeySpec;


@Slf4j
@Service
@DS(DB.CS)

public class FingerprintServiceCoreImpl implements FingerprintCoreService {

    @Override
    public String getFingerprint() {
        try {
            // 使用空密钥创建DefaultMachineFingerprintProvider实例
            byte[] dummyKey = new byte[32]; // 256位空密钥
            SecretKeySpec keySpec = new SecretKeySpec(dummyKey, "AES");
// TODO           DefaultMachineFingerprintProvider provider = new DefaultMachineFingerprintProvider(keySpec);
//            return provider.generateFingerprint();
       return null;
        } catch (Exception e) {
            log.error("获取设备指纹失败", e);
            throw new RuntimeException("获取设备指纹失败", e);
        }
    }


}