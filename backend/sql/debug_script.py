import re

TRANSLATIONS = {
    'SSO系统管理': {'zh_tw': 'SSO系統管理', 'en_us': 'SSO System Management', 'vi_vn': 'Quản lý hệ thống SSO', 'th_th': 'SSO การจัดการระบบ'},
}

with open('i18n_update.sql', 'r', encoding='utf-8') as f:
    lines = f.readlines()

for i, line in enumerate(lines[:5]):
    print(f'Line {i}: {repr(line[:100])}')
    if 'SET menu_name=' in line and 'WHERE menu_id=' in line:
        match = re.search(r"menu_name='([^']+)'", line)
        if match:
            menu_name = match.group(1)
            print(f'  menu_name found: {menu_name}')
            if menu_name in TRANSLATIONS:
                print(f'  Found in TRANSLATIONS')
                trans = TRANSLATIONS[menu_name]
                line = re.sub(r"menu_name_zh_tw=NULL", f"menu_name_zh_tw='{trans['zh_tw']}'", line)
                line = re.sub(r"menu_name_en_us=NULL", f"menu_name_en_us='{trans['en_us']}'", line)
                print(f'  After replace: {repr(line[:100])}')
            else:
                print(f'  NOT Found in TRANSLATIONS')