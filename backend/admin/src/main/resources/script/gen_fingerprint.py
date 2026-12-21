import sys
import random
import json
from typing import Dict


class FingerprintGenerator:
    """设备指纹生成器"""

    def __init__(self):
        """初始化设备指纹生成器"""
        pass

    def generate_serial_number(self) -> str:
        """生成序列号
        返回一个15位的随机字母数字组合序列号
        """
        chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        return ''.join(random.choices(chars, k=15))

    def calculate_luhn_check_digit(self, digits: str) -> str:
        """使用Luhn算法计算校验位
        Luhn算法是一种简单的校验和算法，用于验证各种标识号的有效性

        Args:
            digits: 需要计算校验位的数字字符串

        Returns:
            str: 校验位数字
        """
        total = 0
        for i, digit in enumerate(reversed(digits)):
            n = int(digit)
            if i % 2 == 0:
                n *= 2
                if n > 9:
                    n -= 9
            total += n
        return str((10 - total % 10) % 10)

    def generate_imei(self, tac: str) -> str:
        """生成IMEI
        IMEI (International Mobile Equipment Identity) 是全球唯一的移动设备识别码
        格式: [TAC][SNR][CD]
        - TAC (Type Allocation Code): 型号分配码
        - SNR (Serial Number): 序列号
        - CD (Check Digit): 校验位

        Args:
            tac: TAC码，通常是8位数字

        Returns:
            str: 15位IMEI号码
        """
        # 生成SNR（接下来6位）
        snr = f"{random.randint(0, 999999):06d}"

        # 生成校验位
        imei_without_check_digit = tac + snr
        check_digit = self.calculate_luhn_check_digit(imei_without_check_digit)

        return imei_without_check_digit + check_digit

    def generate_imsi(self, mcc: str, mnc: str) -> str:
        """生成IMSI
        IMSI (International Mobile Subscriber Identity) 是国际移动用户识别码
        格式: [MCC][MNC][MSIN]
        - MCC (Mobile Country Code): 移动国家代码
        - MNC (Mobile Network Code): 移动网络代码
        - MSIN (Mobile Subscriber Identification Number): 移动用户识别码

        Args:
            mcc: MCC码，通常是3位数字
            mnc: MNC码，通常是2-3位数字

        Returns:
            str: 15位IMSI号码
        """
        # 计算MSIN长度，IMSI总长度为15位
        msin_length = 15 - len(mcc) - len(mnc)
        msin = ''.join([str(random.randint(0, 9)) for _ in range(msin_length)])

        return mcc + mnc + msin

    def generate_iccid(self, issuer_id: str = "8986") -> str:
        """生成ICCID
        ICCID (Integrated Circuit Card Identifier) 是集成电路卡识别码(SIM卡编号)
        格式: [MII + 国家码 + 发行者识别号][Individual Account Identification][Check Digit]
        - MII (Major Industry Identifier): 89，电信行业固定值，已包含在 issuer_id 中
        - 国家码 + 发行者识别号: 即 issuer_id，如 8986 代表中国、89886 代表台湾
        - Individual Account Identification: 个人账户识别码
        - Check Digit: 校验位

        Args:
            issuer_id: 发行者识别号，已含 MII 与国家码，如8986代表中国

        Returns:
            str: 19位ICCID号码
        """
        # 账户位长度：ICCID 总长固定 19 位，扣除 issuer_id 与 1 位校验位
        account_length = 19 - len(issuer_id) - 1
        account_id = f"{random.randint(0, 10 ** account_length - 1):0{account_length}d}"

        # 组合除校验位外的所有数字
        iccid_without_check = issuer_id + account_id

        # 计算校验位
        check_digit = self.calculate_luhn_check_digit(iccid_without_check)

        return iccid_without_check + check_digit

    def generate_sn(self) -> str:
        """生成SN号
        SN (Serial Number) 序列号，设备的唯一标识

        Returns:
            str: 12位随机字母数字组合
        """
        # SN号通常是字母数字组合
        chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        return ''.join(random.choices(chars, k=12))

    def generate_android_id(self) -> str:
        """生成Android ID
        Android ID是Android设备上的一个64位的十六进制字符串，
        在设备首次启动时由系统随机生成。
        
        Returns:
            str: 16位十六进制字符串，表示Android ID
        """
        # 生成16位十六进制字符串 (0-9, a-f)
        chars = "0123456789abcdef"
        return ''.join(random.choices(chars, k=16))

    def generate_phone_number(self, country_code: str, phone_prefix: str, number_length: int) -> str:
        """生成手机号码

        Args:
            country_code: 国家代码，如86代表中国
            phone_prefix: 手机号段，如138、155等
            number_length: 号码剩余部分长度，默认为8

        Returns:
            str: 完整的手机号码，格式为 +国家代码+号段+剩余号码
        """
        # 生成剩余数字
        remaining_digits = ''.join([str(random.randint(0, 9)) for _ in range(number_length)])
        return f"+{country_code}{phone_prefix}{remaining_digits}"

    def generate_fingerprint(self, country_code: str , phone_prefix: str,
                             tac: str , mcc: str , mnc: str ,
                             issuer_id: str , phone_length: int ) -> Dict:
        """
        生成完整设备指纹

        Args:
            country_code: 国家代码
            phone_prefix: 手机号前缀
            tac: TAC 码
            mcc: MCC 码
            mnc: MNC 码
            issuer_id: 发行商 ID（用于 ICCID 生成）
            phone_length: 手机号总长度（不含国家代码）

        Returns:
            Dict: 设备指纹信息
        """
        # 计算号码剩余部分长度 = 总长度 - 号段长度
        number_length = int(phone_length) - len(phone_prefix)

        # 生成设备指纹信息
        fingerprint = {
            "phoneNum": self.generate_phone_number(country_code, phone_prefix, number_length),
            "power": f"{random.randint(1, 100)}%",  # 随机生成1-100%的电量
            "serialNumber": self.generate_serial_number(),
            "imei": self.generate_imei(tac),
            "imsi": self.generate_imsi(mcc, mnc),
            "sn": self.generate_sn(),
            "iccid": self.generate_iccid(issuer_id),
            "androidId": self.generate_android_id()  # 新增的Android ID
        }

        return fingerprint


def main():
    """主函数"""
    # 默认参数
    country_code = "86"  # 中国国家代码
    phone_prefix = "138"  # 手机号段
    mcc = "460"  # 中国 MCC
    mnc = "00"  # 中国移动 MNC
    issuer_id = "8986"  # ICCID 发行商 ID（中国）

    # 根据国家代码配置 TAC 和手机号长度
    country_config = {
        "60": {  # 马来西亚
            "tac": random.choice([
                "35050610",  # Samsung Galaxy S24 Ultra
                "35050611",  # Samsung Galaxy S23 Ultra
                "35050612",  # Samsung Galaxy A54
                "35050613",  # Samsung Galaxy A34
                "86749815",  # Xiaomi 14 Ultra
                "86148515",  # Xiaomi Redmi Note 12 Pro
                "86945821",  # OPPO Reno 12 Pro
                "86945822",  # OPPO A78
                "86004116",  # Vivo V27 Pro
                "86004117",  # Vivo Y36
                "35693224",  # Realme GT Neo 5
                "35155406",  # Honor X9b
            ]),
            "phone_length": 10,
        },
        "86": {  # 中国
            "tac": random.choice([
                "86312120",  # Samsung Galaxy S24 Ultra
                "86312121",  # Samsung Galaxy S23 Ultra
                "86312107",  # Huawei Mate 60 Pro
                "86312106",  # Huawei P60 Art
                "86312108",  # Huawei P50 Pro
                "86439604",  # Huawei P40 Pro
                "86749806",  # Xiaomi 14 Ultra
                "86749807",  # Xiaomi 13 Pro
                "86749808",  # Xiaomi 12 Pro
                "86148506",  # Xiaomi Redmi Note 12 Pro
                "86945808",  # OPPO Find X6 Pro
                "86945807",  # OPPO Reno 12 Pro
                "86945809",  # OPPO Reno 11 Pro
                "86004106",  # Vivo X90 Pro
                "86004107",  # Vivo X100 Pro
                "86004108",  # Vivo X80 Pro
            ]),
            "phone_length": 11,
        },
        "1": {  # 美国
            "tac": random.choice([
                "35050561",  # Samsung Galaxy S24 Ultra
                "35050562",  # Samsung Galaxy S23 Ultra
                "35028038",  # Samsung Galaxy S22 Ultra 5G
                "35925006",  # Samsung Galaxy S21
                "35925007",  # Google Pixel 8 Pro
                "35925008",  # Google Pixel 7 Pro
                "35693210",  # Motorola Edge+
                "35693211",  # Motorola Moto G Power
            ]),
            "phone_length": 10,
        },
        "44": {  # 英国
            "tac": random.choice([
                "35050579",  # Samsung Galaxy S24 Ultra
                "35050580",  # Samsung Galaxy S23 Ultra
                "35028040",  # Samsung Galaxy S22 Ultra 5G
                "35925009",  # Google Pixel 8 Pro
                "35693212",  # OnePlus 11
                "35155403",  # Nothing Phone (1)
            ]),
            "phone_length": 10,
        },
        "81": {  # 日本
            "tac": random.choice([
                "35050587",  # Samsung Galaxy S24 Ultra
                "35050588",  # Samsung Galaxy S23 Ultra
                "35028043",  # Samsung Galaxy S22 Ultra 5G
                "35050589",  # Samsung Galaxy A54
                "35925011",  # Google Pixel 8
                "35925012",  # Google Pixel 7a
                "35303703",  # Sony Xperia 1 V
                "35303704",  # Sony Xperia 5 V
                "35155405",  # Sharp Aquos R8
                "35532004",  # Fujitsu Arrows We F-51B
            ]),
            "phone_length": 11,
        },
        "52": {  # 墨西哥
            "tac": random.choice([
                "35050590",  # Samsung Galaxy S23 Ultra
                "35050591",  # Samsung Galaxy A54
                "35050592",  # Samsung Galaxy A34
                "35693219",  # Motorola Edge 40 Pro
                "35693220",  # Motorola Moto G84
                "35693221",  # Motorola Moto G54
                "86148511",  # Xiaomi Redmi Note 12 Pro
                "86148512",  # Xiaomi Redmi 12C
                "86945818",  # OPPO Reno 10 Pro
                "86004113",  # Vivo Y36
            ]),
            "phone_length": 10,
        },
        "62": {  # 印度尼西亚
            "tac": random.choice([
                "35050581",  # Samsung Galaxy S23 Ultra
                "35050582",  # Samsung Galaxy A54
                "86749813",  # Xiaomi 14 Ultra
                "86148507",  # Xiaomi Redmi Note 12 Pro
                "86945812",  # OPPO Reno 12 Pro
                "86945813",  # OPPO A78
                "86004109",  # Vivo X90 Pro
                "86004110",  # Vivo V27
                "35693213",  # Realme GT Neo 5
            ]),
            "phone_length": 10,
        },
        "91": {  # 印度
            "tac": random.choice([
                "35050573",  # Samsung Galaxy S23 Ultra
                "35050583",  # Samsung Galaxy M33
                "86148506",  # Xiaomi Redmi Note 12 Pro
                "86148508",  # Xiaomi Redmi Note 11 Pro
                "35693211",  # OnePlus 11R
                "35693214",  # OnePlus Nord 3
                "35693215",  # Realme GT Neo 3
                "86004112",  # Vivo V25
                "86945815",  # Oppo F23
            ]),
            "phone_length": 10,
        },
        "31": {  # 荷兰
            "tac": random.choice([
                "35050594",  # Samsung Galaxy S24 Ultra
                "35050595",  # Samsung Galaxy S23 Ultra
                "35050596",  # Samsung Galaxy A54
                "35925013",  # Google Pixel 8
                "35693222",  # OnePlus 11
                "86749814",  # Xiaomi 14
            ]),
            "phone_length": 9,
        },
        "84": {  # 越南
            "tac": random.choice([
                "35050597",  # Samsung Galaxy S23 Ultra
                "35050598",  # Samsung Galaxy A54
                "35050599",  # Samsung Galaxy A34
                "86945819",  # OPPO Reno 12 Pro
                "86148513",  # Xiaomi Redmi Note 12 Pro
                "86004114",  # Vivo V27
            ]),
            "phone_length": 9,
        },
        "66": {  # 泰国
            "tac": random.choice([
                "35050600",  # Samsung Galaxy S23 Ultra
                "35050601",  # Samsung Galaxy A54
                "35050602",  # Samsung Galaxy Z Flip5
                "86945820",  # OPPO Reno 12 Pro
                "86004115",  # Vivo V27 Pro
                "86148514",  # Xiaomi Redmi Note 12 Pro
            ]),
            "phone_length": 9,
        },
        "65": {  # 新加坡
            "tac": random.choice([
                "35050603",  # Samsung Galaxy S24 Ultra
                "35050604",  # Samsung Galaxy S23 Ultra
                "35050605",  # Samsung Galaxy Z Fold5
                "35925014",  # Google Pixel 8 Pro
                "35303705",  # iPhone 14 Pro Max
                "35693223",  # OnePlus 11
            ]),
            "phone_length": 8,
        },
        "82": {  # 韩国
            "tac": random.choice([
                "35050606",  # Samsung Galaxy S24 Ultra
                "35050607",  # Samsung Galaxy S23 Ultra
                "35050608",  # Samsung Galaxy Z Flip5
                "35050609",  # Samsung Galaxy A54
                "35303706",  # LG V60 ThinQ
            ]),
            "phone_length": 10,
        },
        "55": {  # 巴西
            "tac": random.choice([
                "35050620",  # Samsung Galaxy S24 Ultra
                "35050621",  # Samsung Galaxy S23 Ultra
                "35028050",  # Samsung Galaxy S22 Ultra 5G
                "35050622",  # Samsung Galaxy A54
                "35050623",  # Samsung Galaxy A34
                "35693230",  # Motorola Edge 40 Pro
                "35693231",  # Motorola Moto G84
                "35693232",  # Motorola Moto G54
                "86148520",  # Xiaomi Redmi Note 12 Pro
                "86148521",  # Xiaomi Redmi 12C
            ]),
            "phone_length": 11,
        }
    }

    # 获取对应国家的配置
    config = country_config.get(country_code, country_config["86"])  # 默认使用中国配置
    tac = config["tac"]
    phone_length = config["phone_length"]

    # 解析命令行参数（可以覆盖自动配置）
    args = sys.argv[1:]
    for i in range(0, len(args), 2):
        if i + 1 < len(args):
            if args[i] == "--country_code":
                country_code = args[i + 1]
                # 如果命令行指定了国家代码，重新获取配置
                config = country_config.get(country_code, country_config["86"])
                tac = config["tac"]
                phone_length = config["phone_length"]
            elif args[i] == "--phone_length":
                phone_length =  args[i + 1]
            elif args[i] == "--phone_prefix":
                phone_prefix = args[i + 1]
            elif args[i] == "--tac":
                tac = args[i + 1]
            elif args[i] == "--mcc":
                mcc = args[i + 1]
            elif args[i] == "--mnc":
                mnc = args[i + 1]
            elif args[i] == "--issuer_id":
                issuer_id = args[i + 1]

    # 创建生成器并生成指纹
    generator = FingerprintGenerator()
    fingerprint = generator.generate_fingerprint(
        country_code=country_code,
        phone_prefix=phone_prefix,
        tac=tac,
        mcc=mcc,
        mnc=mnc,
        issuer_id=issuer_id,
        phone_length=phone_length
    )

    # 以 JSON 格式输出
    print(json.dumps(fingerprint, indent=2, ensure_ascii=False))


if __name__ == "__main__":
    main()
