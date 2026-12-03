import enUS from 'vxe-pc-ui/lib/language/en-US';

import { mergeVxeLocale } from './merge-vxe-locale';

export default mergeVxeLocale(enUS, {
  loading: {
    text: 'Đang tải...',
  },
  table: {
    emptyText: 'Không có dữ liệu',
    customTitle: 'Cài đặt cột',
    customAll: 'Tất cả',
    customConfirm: 'Xác nhận',
    customClose: 'Đóng',
    customCancel: 'Hủy',
    customRestore: 'Khôi phục mặc định',
  },
  toolbar: {
    import: 'Nhập',
    export: 'Xuất',
    print: 'In',
    refresh: 'Làm mới',
    zoomIn: 'Toàn màn hình',
    zoomOut: 'Thu nhỏ',
    custom: 'Cài đặt cột',
    customAll: 'Tất cả',
    customConfirm: 'Xác nhận',
    customRestore: 'Đặt lại',
    fixedLeft: 'Cố định trái',
    fixedRight: 'Cố định phải',
    cancelFixed: 'Bỏ cố định',
  },
  pager: {
    goto: 'Đi',
    gotoTitle: 'Số trang',
    pagesize: '{0} mục/trang',
    total: 'Tổng {0} bản ghi',
    pageClassifier: 'Trang',
    homePage: 'Trang đầu',
    homePageTitle: 'Trang đầu',
    prevPage: 'Trang trước',
    prevPageTitle: 'Trang trước',
    nextPage: 'Trang sau',
    nextPageTitle: 'Trang sau',
    prevJump: 'Nhảy lên trang',
    prevJumpTitle: 'Nhảy lên trang',
    nextJump: 'Nhảy xuống trang',
    nextJumpTitle: 'Nhảy xuống trang',
    endPage: 'Trang cuối',
    endPageTitle: 'Trang cuối',
  },
});
