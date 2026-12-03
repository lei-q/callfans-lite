import re

line = "SET menu_name='SSO系统管理', menu_name_zh_tw=NULL, menu_name_en_us=NULL, menu_name_vi_vn=NULL, menu_name_th_th=NULL, parent_id=0"
print('Original:', line)

line = re.sub(r"menu_name_zh_tw=NULL", "menu_name_zh_tw='SSO系統管理'", line)
print('After zh_tw:', line)

line = re.sub(r"menu_name_en_us=NULL", "menu_name_en_us='SSO System Management'", line)
print('After en_us:', line)