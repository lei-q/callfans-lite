import enUS from 'vxe-pc-ui/lib/language/en-US';

import { mergeVxeLocale } from './merge-vxe-locale';

export default mergeVxeLocale(enUS, {
  loading: {
    text: 'กำลังโหลด...',
  },
  table: {
    emptyText: 'ไม่มีข้อมูล',
    customTitle: 'ตั้งค่าคอลัมน์',
    customAll: 'ทั้งหมด',
    customConfirm: 'ยืนยัน',
    customClose: 'ปิด',
    customCancel: 'ยกเลิก',
    customRestore: 'คืนค่าเริ่มต้น',
  },
  toolbar: {
    import: 'นำเข้า',
    export: 'ส่งออก',
    print: 'พิมพ์',
    refresh: 'รีเฟรช',
    zoomIn: 'เต็มหน้าจอ',
    zoomOut: 'ย่อหน้าจอ',
    custom: 'ตั้งค่าคอลัมน์',
    customAll: 'ทั้งหมด',
    customConfirm: 'ยืนยัน',
    customRestore: 'รีเซ็ต',
    fixedLeft: 'ตรึงซ้าย',
    fixedRight: 'ตรึงขวา',
    cancelFixed: 'ยกเลิกการตรึง',
  },
  pager: {
    goto: 'ไป',
    gotoTitle: 'หมายเลขหน้า',
    pagesize: '{0} รายการ/หน้า',
    total: 'ทั้งหมด {0} รายการ',
    pageClassifier: 'หน้า',
    homePage: 'หน้าแรก',
    homePageTitle: 'หน้าแรก',
    prevPage: 'หน้าก่อนหน้า',
    prevPageTitle: 'หน้าก่อนหน้า',
    nextPage: 'หน้าถัดไป',
    nextPageTitle: 'หน้าถัดไป',
    prevJump: 'ข้ามไปหน้าก่อนหน้า',
    prevJumpTitle: 'ข้ามไปหน้าก่อนหน้า',
    nextJump: 'ข้ามไปหน้าถัดไป',
    nextJumpTitle: 'ข้ามไปหน้าถัดไป',
    endPage: 'หน้าสุดท้าย',
    endPageTitle: 'หน้าสุดท้าย',
  },
});
