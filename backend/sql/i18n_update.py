import re

TRANSLATIONS = {
    'SSO系统管理': {'zh_tw': 'SSO系統管理', 'en_us': 'SSO System Management', 'vi_vn': 'Quản lý hệ thống SSO', 'th_th': 'SSO การจัดการระบบ'},
    '系统监控': {'zh_tw': '系統監控', 'en_us': 'System Monitoring', 'vi_vn': 'Giám sát hệ thống', 'th_th': 'การตรวจสอบระบบ'},
    '系统工具': {'zh_tw': '系統工具', 'en_us': 'System Tools', 'vi_vn': 'Công cụ hệ thống', 'th_th': 'เครื่องมือระบบ'},
    '云手机': {'zh_tw': '雲手機', 'en_us': 'Mobile', 'vi_vn': 'Điện thoại di động', 'th_th': 'โทรศัพท์มือถือ'},
    '用户管理': {'zh_tw': '用戶管理', 'en_us': 'User Management', 'vi_vn': 'Quản lý người dùng', 'th_th': 'การจัดการผู้ใช้'},
    '角色管理': {'zh_tw': '角色管理', 'en_us': 'Role Management', 'vi_vn': 'Quản lý vai trò', 'th_th': 'การจัดการบทบาท'},
    '菜单管理': {'zh_tw': '菜單管理', 'en_us': 'Menu Management', 'vi_vn': 'Quản lý menu', 'th_th': 'การจัดการเมนู'},
    '部门管理': {'zh_tw': '部門管理', 'en_us': 'Department Management', 'vi_vn': 'Quản lý phòng ban', 'th_th': 'การจัดการแผนก'},
    '岗位管理': {'zh_tw': '崗位管理', 'en_us': 'Post Management', 'vi_vn': 'Quản lý vị trí', 'th_th': 'การจัดการตำแหน่ง'},
    '字典管理': {'zh_tw': '字典管理', 'en_us': 'Dictionary Management', 'vi_vn': 'Quản lý từ điển', 'th_th': 'การจัดการพจนานุกรม'},
    '参数设置': {'zh_tw': '參數設置', 'en_us': 'Parameter Settings', 'vi_vn': 'Cài đặt tham số', 'th_th': 'ตั้งค่าพารามิเตอร์'},
    '通知公告': {'zh_tw': '通知公告', 'en_us': 'Notification', 'vi_vn': 'Thông báo', 'th_th': 'การแจ้งเตือน'},
    '日志管理': {'zh_tw': '日誌管理', 'en_us': 'Log Management', 'vi_vn': 'Quản lý nhật ký', 'th_th': 'การจัดการบันทึก'},
    '在线用户': {'zh_tw': '線上用戶', 'en_us': 'Online Users', 'vi_vn': 'Người dùng trực tuyến', 'th_th': 'ผู้ใช้ออนไลน์'},
    '定时任务': {'zh_tw': '定時任務', 'en_us': 'Scheduled Tasks', 'vi_vn': 'Công việc định kỳ', 'th_th': 'งานกำหนดเวลา'},
    '数据监控': {'zh_tw': '數據監控', 'en_us': 'Data Monitoring', 'vi_vn': 'Giám sát dữ liệu', 'th_th': 'การตรวจสอบข้อมูล'},
    '服务监控': {'zh_tw': '服務監控', 'en_us': 'Service Monitoring', 'vi_vn': 'Giám sát dịch vụ', 'th_th': 'การตรวจสอบบริการ'},
    '缓存监控': {'zh_tw': '緩存監控', 'en_us': 'Cache Monitoring', 'vi_vn': 'Giám sát bộ đệm', 'th_th': 'การตรวจสอบแคช'},
    '缓存列表': {'zh_tw': '緩存列表', 'en_us': 'Cache List', 'vi_vn': 'Danh sách bộ đệm', 'th_th': 'รายการแคช'},
    '表单构建': {'zh_tw': '表單構建', 'en_us': 'Form Builder', 'vi_vn': 'Xây dựng biểu mẫu', 'th_th': 'สร้างฟอร์ม'},
    '代码生成': {'zh_tw': '程式碼生成', 'en_us': 'Code Generation', 'vi_vn': 'Tạo mã nguồn', 'th_th': 'การสร้างโค้ด'},
    '系统接口': {'zh_tw': '系統介面', 'en_us': 'System API', 'vi_vn': 'Giao diện hệ thống', 'th_th': 'API ระบบ'},
    '操作日志': {'zh_tw': '操作日誌', 'en_us': 'Operation Log', 'vi_vn': 'Nhật ký hoạt động', 'th_th': 'บันทึกการดำเนินการ'},
    '登录日志': {'zh_tw': '登入日誌', 'en_us': 'Login Log', 'vi_vn': 'Nhật ký đăng nhập', 'th_th': 'บันทึกการเข้าสู่ระบบ'},
    '用户查询': {'zh_tw': '用戶查詢', 'en_us': 'User Query', 'vi_vn': 'Tìm kiếm người dùng', 'th_th': 'ค้นหาผู้ใช้'},
    '用户新增': {'zh_tw': '用戶新增', 'en_us': 'Add User', 'vi_vn': 'Thêm người dùng', 'th_th': 'เพิ่มผู้ใช้'},
    '用户修改': {'zh_tw': '用戶修改', 'en_us': 'Edit User', 'vi_vn': 'Sửa người dùng', 'th_th': 'แก้ไขผู้ใช้'},
    '用户删除': {'zh_tw': '用戶刪除', 'en_us': 'Delete User', 'vi_vn': 'Xóa người dùng', 'th_th': 'ลบผู้ใช้'},
    '用户导出': {'zh_tw': '用戶匯出', 'en_us': 'Export User', 'vi_vn': 'Xuất người dùng', 'th_th': 'ส่งออกผู้ใช้'},
    '用户导入': {'zh_tw': '用戶匯入', 'en_us': 'Import User', 'vi_vn': 'Nhập người dùng', 'th_th': 'นำเข้าผู้ใช้'},
    '重置密码': {'zh_tw': '重置密碼', 'en_us': 'Reset Password', 'vi_vn': 'Đặt lại mật khẩu', 'th_th': 'รีเซ็ตรหัสผ่าน'},
    '角色查询': {'zh_tw': '角色查詢', 'en_us': 'Role Query', 'vi_vn': 'Tìm kiếm vai trò', 'th_th': 'ค้นหาบทบาท'},
    '角色新增': {'zh_tw': '角色新增', 'en_us': 'Add Role', 'vi_vn': 'Thêm vai trò', 'th_th': 'เพิ่มบทบาท'},
    '角色修改': {'zh_tw': '角色修改', 'en_us': 'Edit Role', 'vi_vn': 'Sửa vai trò', 'th_th': 'แก้ไขบทบาท'},
    '角色删除': {'zh_tw': '角色刪除', 'en_us': 'Delete Role', 'vi_vn': 'Xóa vai trò', 'th_th': 'ลบบทบาท'},
    '角色导出': {'zh_tw': '角色匯出', 'en_us': 'Export Role', 'vi_vn': 'Xuất vai trò', 'th_th': 'ส่งออกบทบาท'},
    '菜单查询': {'zh_tw': '菜單查詢', 'en_us': 'Menu Query', 'vi_vn': 'Tìm kiếm menu', 'th_th': 'ค้นหาเมนู'},
    '菜单新增': {'zh_tw': '菜單新增', 'en_us': 'Add Menu', 'vi_vn': 'Thêm menu', 'th_th': 'เพิ่มเมนู'},
    '菜单修改': {'zh_tw': '菜單修改', 'en_us': 'Edit Menu', 'vi_vn': 'Sửa menu', 'th_th': 'แก้ไขเมนู'},
    '菜单删除': {'zh_tw': '菜單刪除', 'en_us': 'Delete Menu', 'vi_vn': 'Xóa menu', 'th_th': 'ลบเมนู'},
    '部门查询': {'zh_tw': '部門查詢', 'en_us': 'Department Query', 'vi_vn': 'Tìm kiếm phòng ban', 'th_th': 'ค้นหาแผนก'},
    '部门新增': {'zh_tw': '部門新增', 'en_us': 'Add Department', 'vi_vn': 'Thêm phòng ban', 'th_th': 'เพิ่มแผนก'},
    '部门修改': {'zh_tw': '部門修改', 'en_us': 'Edit Department', 'vi_vn': 'Sửa phòng ban', 'th_th': 'แก้ไขแผนก'},
    '部门删除': {'zh_tw': '部門刪除', 'en_us': 'Delete Department', 'vi_vn': 'Xóa phòng ban', 'th_th': 'ลบแผนก'},
    '岗位查询': {'zh_tw': '崗位查詢', 'en_us': 'Post Query', 'vi_vn': 'Tìm kiếm vị trí', 'th_th': 'ค้นหาตำแหน่ง'},
    '岗位新增': {'zh_tw': '崗位新增', 'en_us': 'Add Post', 'vi_vn': 'Thêm vị trí', 'th_th': 'เพิ่มตำแหน่ง'},
    '岗位修改': {'zh_tw': '崗位修改', 'en_us': 'Edit Post', 'vi_vn': 'Sửa vị trí', 'th_th': 'แก้ไขตำแหน่ง'},
    '岗位删除': {'zh_tw': '崗位刪除', 'en_us': 'Delete Post', 'vi_vn': 'Xóa vị trí', 'th_th': 'ลบตำแหน่ง'},
    '岗位导出': {'zh_tw': '崗位匯出', 'en_us': 'Export Post', 'vi_vn': 'Xuất vị trí', 'th_th': 'ส่งออกตำแหน่ง'},
    '字典查询': {'zh_tw': '字典查詢', 'en_us': 'Dictionary Query', 'vi_vn': 'Tìm kiếm từ điển', 'th_th': 'ค้นหาพจนานุกรม'},
    '字典新增': {'zh_tw': '字典新增', 'en_us': 'Add Dictionary', 'vi_vn': 'Thêm từ điển', 'th_th': 'เพิ่มพจนานุกรม'},
    '字典修改': {'zh_tw': '字典修改', 'en_us': 'Edit Dictionary', 'vi_vn': 'Sửa từ điển', 'th_th': 'แก้ไขพจนานุกรม'},
    '字典删除': {'zh_tw': '字典刪除', 'en_us': 'Delete Dictionary', 'vi_vn': 'Xóa từ điển', 'th_th': 'ลบพจนานุกรม'},
    '字典导出': {'zh_tw': '字典匯出', 'en_us': 'Export Dictionary', 'vi_vn': 'Xuất từ điển', 'th_th': 'ส่งออกพจนานุกรม'},
    '参数查询': {'zh_tw': '參數查詢', 'en_us': 'Parameter Query', 'vi_vn': 'Tìm kiếm tham số', 'th_th': 'ค้นหาพารามิเตอร์'},
    '参数新增': {'zh_tw': '參數新增', 'en_us': 'Add Parameter', 'vi_vn': 'Thêm tham số', 'th_th': 'เพิ่มพารามิเตอร์'},
    '参数修改': {'zh_tw': '參數修改', 'en_us': 'Edit Parameter', 'vi_vn': 'Sửa tham số', 'th_th': 'แก้ไขพารามิเตอร์'},
    '参数删除': {'zh_tw': '參數刪除', 'en_us': 'Delete Parameter', 'vi_vn': 'Xóa tham số', 'th_th': 'ลบพารามิเตอร์'},
    '参数导出': {'zh_tw': '參數匯出', 'en_us': 'Export Parameter', 'vi_vn': 'Xuất tham số', 'th_th': 'ส่งออกพารามิเตอร์'},
    '公告查询': {'zh_tw': '公告查詢', 'en_us': 'Announcement Query', 'vi_vn': 'Tìm kiếm thông báo', 'th_th': 'ค้นหาการประกาศ'},
    '公告新增': {'zh_tw': '公告新增', 'en_us': 'Add Announcement', 'vi_vn': 'Thêm thông báo', 'th_th': 'เพิ่มการประกาศ'},
    '公告修改': {'zh_tw': '公告修改', 'en_us': 'Edit Announcement', 'vi_vn': 'Sửa thông báo', 'th_th': 'แก้ไขการประกาศ'},
    '公告删除': {'zh_tw': '公告刪除', 'en_us': 'Delete Announcement', 'vi_vn': 'Xóa thông báo', 'th_th': 'ลบการประกาศ'},
    '操作查询': {'zh_tw': '操作查詢', 'en_us': 'Operation Query', 'vi_vn': 'Tìm kiếm hoạt động', 'th_th': 'ค้นหาการดำเนินการ'},
    '操作删除': {'zh_tw': '操作刪除', 'en_us': 'Delete Operation', 'vi_vn': 'Xóa hoạt động', 'th_th': 'ลบการดำเนินการ'},
    '日志导出': {'zh_tw': '日誌匯出', 'en_us': 'Export Log', 'vi_vn': 'Xuất nhật ký', 'th_th': 'ส่งออกบันทึก'},
    '登录查询': {'zh_tw': '登入查詢', 'en_us': 'Login Query', 'vi_vn': 'Tìm kiếm đăng nhập', 'th_th': 'ค้นหาการเข้าสู่ระบบ'},
    '登录删除': {'zh_tw': '登入刪除', 'en_us': 'Delete Login', 'vi_vn': 'Xóa đăng nhập', 'th_th': 'ลบการเข้าสู่ระบบ'},
    '账户解锁': {'zh_tw': '帳戶解鎖', 'en_us': 'Unlock Account', 'vi_vn': 'Mở khóa tài khoản', 'th_th': 'ปลดล็อกบัญชี'},
    '在线查询': {'zh_tw': '線上查詢', 'en_us': 'Online Query', 'vi_vn': 'Tìm kiếm trực tuyến', 'th_th': 'ค้นหาออนไลน์'},
    '批量强退': {'zh_tw': '批量強退', 'en_us': 'Batch Force Logout', 'vi_vn': 'Đăng xuất hàng loạt', 'th_th': 'ออกระบบจำนวนมาก'},
    '单条强退': {'zh_tw': '單條強退', 'en_us': 'Single Force Logout', 'vi_vn': 'Đăng xuất đơn lẻ', 'th_th': 'ออกระบบรายเดี่ยว'},
    '任务查询': {'zh_tw': '任務查詢', 'en_us': 'Task Query', 'vi_vn': 'Tìm kiếm công việc', 'th_th': 'ค้นหางาน'},
    '任务新增': {'zh_tw': '任務新增', 'en_us': 'Add Task', 'vi_vn': 'Thêm công việc', 'th_th': 'เพิ่มงาน'},
    '任务修改': {'zh_tw': '任務修改', 'en_us': 'Edit Task', 'vi_vn': 'Sửa công việc', 'th_th': 'แก้ไขงาน'},
    '任务删除': {'zh_tw': '任務刪除', 'en_us': 'Delete Task', 'vi_vn': 'Xóa công việc', 'th_th': 'ลบงาน'},
    '状态修改': {'zh_tw': '狀態修改', 'en_us': 'Status Edit', 'vi_vn': 'Sửa trạng thái', 'th_th': 'แก้ไขสถานะ'},
    '任务导出': {'zh_tw': '任務匯出', 'en_us': 'Export Task', 'vi_vn': 'Xuất công việc', 'th_th': 'ส่งออกงาน'},
    '生成查询': {'zh_tw': '生成查詢', 'en_us': 'Generation Query', 'vi_vn': 'Tìm kiếm tạo', 'th_th': 'ค้นหาการสร้าง'},
    '生成修改': {'zh_tw': '生成修改', 'en_us': 'Edit Generation', 'vi_vn': 'Sửa tạo', 'th_th': 'แก้ไขการสร้าง'},
    '生成删除': {'zh_tw': '生成刪除', 'en_us': 'Delete Generation', 'vi_vn': 'Xóa tạo', 'th_th': 'ลบการสร้าง'},
    '导入代码': {'zh_tw': '匯入程式碼', 'en_us': 'Import Code', 'vi_vn': 'Nhập mã nguồn', 'th_th': 'นำเข้าโค้ด'},
    '预览代码': {'zh_tw': '預覽程式碼', 'en_us': 'Preview Code', 'vi_vn': 'Xem trước mã nguồn', 'th_th': 'ดูตัวอย่างโค้ด'},
    '生成代码': {'zh_tw': '生成程式碼', 'en_us': 'Generate Code', 'vi_vn': 'Tạo mã nguồn', 'th_th': 'สร้างโค้ด'},
    '应用管理': {'zh_tw': '應用管理', 'en_us': 'Application Management', 'vi_vn': 'Quản lý ứng dụng', 'th_th': 'การจัดการแอปพลิเคชัน'},
    '应用信息查询': {'zh_tw': '應用資訊查詢', 'en_us': 'App Info Query', 'vi_vn': 'Tìm kiếm thông tin ứng dụng', 'th_th': 'ค้นหาข้อมูลแอป'},
    '应用信息新增': {'zh_tw': '應用資訊新增', 'en_us': 'Add App Info', 'vi_vn': 'Thêm thông tin ứng dụng', 'th_th': 'เพิ่มข้อมูลแอป'},
    '应用信息修改': {'zh_tw': '應用資訊修改', 'en_us': 'Edit App Info', 'vi_vn': 'Sửa thông tin ứng dụng', 'th_th': 'แก้ไขข้อมูลแอป'},
    '应用信息删除': {'zh_tw': '應用資訊刪除', 'en_us': 'Delete App Info', 'vi_vn': 'Xóa thông tin ứng dụng', 'th_th': 'ลบข้อมูลแอป'},
    '应用信息导出': {'zh_tw': '應用資訊匯出', 'en_us': 'Export App Info', 'vi_vn': 'Xuất thông tin ứng dụng', 'th_th': 'ส่งออกข้อมูลแอป'},
    '大屏': {'zh_tw': '大螢幕', 'en_us': 'Large Screen', 'vi_vn': 'Màn hình lớn', 'th_th': 'หน้าจอขนาดใหญ่'},
    '充电桩': {'zh_tw': '充電樁', 'en_us': 'Charging Pile', 'vi_vn': 'Cột sạc', 'th_th': 'เสาเชื่อมต่อชาร์จ'},
    '储能': {'zh_tw': '儲能', 'en_us': 'Energy Storage', 'vi_vn': 'Lưu trữ năng lượng', 'th_th': 'การเก็บพลังงาน'},
    '站点管理': {'zh_tw': '站點管理', 'en_us': 'Site Management', 'vi_vn': 'Quản lý trang', 'th_th': 'การจัดการไซต์'},
    '概览': {'zh_tw': '概覽', 'en_us': 'Overview', 'vi_vn': 'Tổng quan', 'th_th': 'ภาพรวม'},
    '源网荷储': {'zh_tw': '源網荷儲', 'en_us': 'Source Network Load Storage', 'vi_vn': 'Lưu trữ tải mạng nguồn', 'th_th': 'การจัดเก็บโหลดเครือข่าย'},
    '新增': {'zh_tw': '新增', 'en_us': 'Add', 'vi_vn': 'Thêm', 'th_th': 'เพิ่ม'},
    '查询': {'zh_tw': '查詢', 'en_us': 'Query', 'vi_vn': 'Tìm kiếm', 'th_th': 'ค้นหา'},
    'sa': {'zh_tw': 'sa', 'en_us': 'sa', 'vi_vn': 'sa', 'th_th': 'sa'},
    'fas': {'zh_tw': 'fas', 'en_us': 'fas', 'vi_vn': 'fas', 'th_th': 'fas'},
    '首页': {'zh_tw': '首頁', 'en_us': 'Home', 'vi_vn': 'Trang chủ', 'th_th': 'หน้าแรก'},
    '作业趋势': {'zh_tw': '作業趨勢', 'en_us': 'Job Trend', 'vi_vn': 'Xu hướng công việc', 'th_th': 'แนวโน้มงาน'},
    '路由列表': {'zh_tw': '路由列表', 'en_us': 'Route List', 'vi_vn': 'Danh sách tuyến đường', 'th_th': 'รายการเส้นทาง'},
    '路由新增': {'zh_tw': '路由新增', 'en_us': 'Add Route', 'vi_vn': 'Thêm tuyến đường', 'th_th': 'เพิ่มเส้นทาง'},
    '路由编辑': {'zh_tw': '路由編輯', 'en_us': 'Edit Route', 'vi_vn': 'Sửa tuyến đường', 'th_th': 'แก้ไขเส้นทาง'},
    '路由查询': {'zh_tw': '路由查詢', 'en_us': 'Route Query', 'vi_vn': 'Tìm kiếm tuyến đường', 'th_th': 'ค้นหาเส้นทาง'},
    '路由移除': {'zh_tw': '路由移除', 'en_us': 'Remove Route', 'vi_vn': 'Xóa tuyến đường', 'th_th': 'ลบเส้นทาง'},
    '路由导入': {'zh_tw': '路由匯入', 'en_us': 'Import Route', 'vi_vn': 'Nhập tuyến đường', 'th_th': 'นำเข้าเส้นทาง'},
    '路由导出': {'zh_tw': '路由匯出', 'en_us': 'Export Route', 'vi_vn': 'Xuất tuyến đường', 'th_th': 'ส่งออกเส้นทาง'},
    '社媒中心': {'zh_tw': '社媒中心', 'en_us': 'Social Media Center', 'vi_vn': 'Trung tâm truyền thông xã hội', 'th_th': 'ศูนย์สื่อสังคม'},
    '设备管理': {'zh_tw': '設備管理', 'en_us': 'Device Management', 'vi_vn': 'Quản lý thiết bị', 'th_th': 'การจัดการอุปกรณ์'},
    '投屏矩阵': {'zh_tw': '投屏矩陣', 'en_us': 'Screen Projection Matrix', 'vi_vn': 'Ma trận chiếu màn hình', 'th_th': 'เมทริกซ์โปรเจคชัน'},
    '任务管理': {'zh_tw': '任務管理', 'en_us': 'Task Management', 'vi_vn': 'Quản lý công việc', 'th_th': 'การจัดการงาน'},
    '查询（必选）': {'zh_tw': '查詢（必選）', 'en_us': 'Query (Required)', 'vi_vn': 'Tìm kiếm (Bắt buộc)', 'th_th': 'ค้นหา (จำเป็น)'},
    'test': {'zh_tw': 'test', 'en_us': 'test', 'vi_vn': 'test', 'th_th': 'test'},
    '手机管理': {'zh_tw': '手機管理', 'en_us': 'Mobile Phone Management', 'vi_vn': 'Quản lý điện thoại', 'th_th': 'การจัดการโทรศัพท์'},
    '分组管理': {'zh_tw': '分組管理', 'en_us': 'Group Management', 'vi_vn': 'Quản lý nhóm', 'th_th': 'การจัดการกลุ่ม'},
    '新增、编辑': {'zh_tw': '新增、編輯', 'en_us': 'Add/Edit', 'vi_vn': 'Thêm/Sửa', 'th_th': 'เพิ่ม/แก้ไข'},
    '导入': {'zh_tw': '匯入', 'en_us': 'Import', 'vi_vn': 'Nhập', 'th_th': 'นำเข้า'},
    '详情': {'zh_tw': '詳情', 'en_us': 'Detail', 'vi_vn': 'Chi tiết', 'th_th': 'รายละเอียด'},
    '删除': {'zh_tw': '刪除', 'en_us': 'Delete', 'vi_vn': 'Xóa', 'th_th': 'ลบ'},
    '新增、编辑、批量编辑': {'zh_tw': '新增、編輯、批量編輯', 'en_us': 'Add/Edit/Batch Edit', 'vi_vn': 'Thêm/Sửa/Sửa hàng loạt', 'th_th': 'เพิ่ม/แก้ไข/แก้ไขชุดใหญ่'},
    '删除、批量删除': {'zh_tw': '刪除、批量刪除', 'en_us': 'Delete/Batch Delete', 'vi_vn': 'Xóa/Xóa hàng loạt', 'th_th': 'ลบ/ลบชุดใหญ่'},
    '内容中心': {'zh_tw': '內容中心', 'en_us': 'Content Center', 'vi_vn': 'Trung tâm nội dung', 'th_th': 'ศูนย์เนื้อหา'},
    'AIGC(测试版本)': {'zh_tw': 'AIGC(測試版本)', 'en_us': 'AIGC (Test Version)', 'vi_vn': 'AIGC (Phiên bản thử nghiệm)', 'th_th': 'AIGC (เวอร์ชันทดสอบ)'},
    '重新登陆': {'zh_tw': '重新登入', 'en_us': 'Sign In Again', 'vi_vn': 'Đăng nhập lại', 'th_th': 'ลงชื่อเข้าใช้อีกครั้ง'},
    '批量登录': {'zh_tw': '批量登入', 'en_us': 'Batch Login', 'vi_vn': 'Đăng nhập hàng loạt', 'th_th': 'ลงชื่อเข้าใช้จำนวนมาก'},
    '计划管理': {'zh_tw': '計劃管理', 'en_us': 'Plan Management', 'vi_vn': 'Quản lý kế hoạch', 'th_th': 'การจัดการแผน'},
    '复制': {'zh_tw': '複製', 'en_us': 'Copy', 'vi_vn': 'Sao chép', 'th_th': 'คัดลอก'},
    'TikTok': {'zh_tw': 'TikTok', 'en_us': 'TikTok', 'vi_vn': 'TikTok', 'th_th': 'TikTok'},
    'Facebook': {'zh_tw': 'Facebook', 'en_us': 'Facebook', 'vi_vn': 'Facebook', 'th_th': 'Facebook'},
    'Twitter': {'zh_tw': 'Twitter', 'en_us': 'Twitter', 'vi_vn': 'Twitter', 'th_th': 'Twitter'},
    'YouTube': {'zh_tw': 'YouTube', 'en_us': 'YouTube', 'vi_vn': 'YouTube', 'th_th': 'YouTube'},
    'INS': {'zh_tw': 'INS', 'en_us': 'INS', 'vi_vn': 'INS', 'th_th': 'INS'},
    '模板库': {'zh_tw': '模板庫', 'en_us': 'Template Library', 'vi_vn': 'Thư viện mẫu', 'th_th': 'ห้องสมุดเทมเพลต'},
    '素材库': {'zh_tw': '素材庫', 'en_us': 'Material Library', 'vi_vn': 'Thư viện tài liệu', 'th_th': 'ห้องสมุดวัสดุ'},
    '抖音': {'zh_tw': '抖音', 'en_us': 'Douyin', 'vi_vn': 'Douyin', 'th_th': 'Douyin'},
    '小红书': {'zh_tw': '小紅書', 'en_us': 'Xiaohongshu', 'vi_vn': 'Xiaohongshu', 'th_th': 'Xiaohongshu'},
    '系统管理': {'zh_tw': '系統管理', 'en_us': 'System Management', 'vi_vn': 'Quản lý hệ thống', 'th_th': 'การจัดการระบบ'},
    '文本库': {'zh_tw': '文本庫', 'en_us': 'Text Library', 'vi_vn': 'Thư viện văn bản', 'th_th': 'ห้องสมุดข้อความ'},
    '项目切换按钮': {'zh_tw': '項目切換按鈕', 'en_us': 'Project Switch Button', 'vi_vn': 'Nút chuyển đổi dự án', 'th_th': 'ปุ่มเปลี่ยนโครงการ'},
    '网络配置': {'zh_tw': '網絡配置', 'en_us': 'Network Configuration', 'vi_vn': 'Cấu hình mạng', 'th_th': 'การกำหนดค่าเครือข่าย'},
    'AI插件库': {'zh_tw': 'AI插件庫', 'en_us': 'AI Plugin Library', 'vi_vn': 'Thư viện plugin AI', 'th_th': 'ห้องสมุดปลั๊กอิน AI'},
    '管理插件': {'zh_tw': '管理插件', 'en_us': 'Manage Plugins', 'vi_vn': 'Quản lý plugin', 'th_th': 'จัดการปลั๊กอิน'},
    '社媒账号管理': {'zh_tw': '社媒賬號管理', 'en_us': 'Social Media Account Management', 'vi_vn': 'Quản lý tài khoản truyền thông xã hội', 'th_th': 'การจัดการบัญชีสื่อสังคม'},
    '酷安': {'zh_tw': '酷安', 'en_us': 'Coolapk', 'vi_vn': 'Coolapk', 'th_th': 'Coolapk'},
    '数据中心': {'zh_tw': '數據中心', 'en_us': 'Data Center', 'vi_vn': 'Trung tâm dữ liệu', 'th_th': 'ศูนย์ข้อมูล'},
    '矩阵账号数据监控': {'zh_tw': '矩陣賬號數據監控', 'en_us': 'Matrix Account Data Monitoring', 'vi_vn': 'Giám sát dữ liệu tài khoản ma trận', 'th_th': 'การตรวจสอบข้อมูลบัญชีเมทริกซ์'},
    '新浪微博': {'zh_tw': '新浪微博', 'en_us': 'Sina Weibo', 'vi_vn': 'Sina Weibo', 'th_th': 'Sina Weibo'},
    '新的测试12': {'zh_tw': '新的測試12', 'en_us': 'New Test 12', 'vi_vn': 'Kiểm thử mới 12', 'th_th': 'ทดสอบใหม่ 12'},
    '调度中心': {'zh_tw': '調度中心', 'en_us': 'Dispatch Center', 'vi_vn': 'Trung tâm điều phối', 'th_th': 'ศูนย์ส่ง'},
    '啊倒萨': {'zh_tw': '啊倒薩', 'en_us': 'adaosa', 'vi_vn': 'adaosa', 'th_th': 'adaosa'},
    '单体应用': {'zh_tw': '單體應用', 'en_us': 'Single Application', 'vi_vn': 'Ứng dụng đơn lẻ', 'th_th': 'แอปพลิเคชันเดี่ยว'},
    'solo应用': {'zh_tw': 'solo應用', 'en_us': 'Solo Application', 'vi_vn': 'Ứng dụng solo', 'th_th': 'แอปพลิเคชันโซโล'}
}


def process_sql_file(input_file, output_file):
    with open(input_file, 'r', encoding='utf-8') as f:
        content = f.read()

    def replace_null(match):
        menu_name = match.group(1)
        zh_tw_val = match.group(2)
        en_us_val = match.group(3)
        vi_vn_val = match.group(4)
        th_th_val = match.group(5)

        if menu_name in TRANSLATIONS:
            trans = TRANSLATIONS[menu_name]
            if zh_tw_val == 'NULL':
                zh_tw_val = f"'{trans['zh_tw']}'"
            if en_us_val == 'NULL':
                en_us_val = f"'{trans['en_us']}'"
            if vi_vn_val == 'NULL':
                vi_vn_val = f"'{trans['vi_vn']}'"
            if th_th_val == 'NULL':
                th_th_val = f"'{trans['th_th']}'"

        return f"menu_name='{menu_name}', menu_name_zh_tw={zh_tw_val}, menu_name_en_us={en_us_val}, menu_name_vi_vn={vi_vn_val}, menu_name_th_th={th_th_val}"

    pattern = r"menu_name='([^']+)', menu_name_zh_tw=(\w+|'[^']*'), menu_name_en_us=(\w+|'[^']*'), menu_name_vi_vn=(\w+|'[^']*'), menu_name_th_th=(\w+|'[^']*')"
    content = re.sub(pattern, replace_null, content)

    with open(output_file, 'w', encoding='utf-8') as f:
        f.write(content)

    print(f"处理完成，输出文件: {output_file}")


if __name__ == '__main__':
    input_file = 'd:\\workspace-open\\callfans-standard\\sql\\i18n_update.sql'
    output_file = 'd:\\workspace-open\\callfans-standard\\sql\\i18n_update_completed.sql'
    process_sql_file(input_file, output_file)