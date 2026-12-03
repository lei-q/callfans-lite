package cn.callfans.framework.local;

import cn.callfans.commons.core.domain.entity.SysUser;
import cn.callfans.commons.core.domain.entity.SysUsers;
import cn.callfans.commons.local.ISysUserService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 本机用户查询：直接读 sys_user 表（只读）。登录身份来自 OneCloud 平台账号，映射成本机用户 user_id=1，
 * 这里只服务于业务模块按 id / 名字查「创建人 / 负责人」。
 */
@Service
public class LocalUserService implements ISysUserService {
    private static final String COLS = "user_id, dept_id, user_name, nick_name, email, phonenumber, sex, avatar, status, del_flag, remark";
    private static final RowMapper<SysUser> MAPPER = (rs, i) -> {
        SysUser u = new SysUser();
        u.setUserId(rs.getLong("user_id"));
        long dept = rs.getLong("dept_id");
        u.setDeptId(rs.wasNull() ? null : dept);
        u.setUserName(rs.getString("user_name"));
        u.setNickName(rs.getString("nick_name"));
        u.setEmail(rs.getString("email"));
        u.setPhonenumber(rs.getString("phonenumber"));
        u.setSex(rs.getString("sex"));
        u.setAvatar(rs.getString("avatar"));
        u.setStatus(rs.getString("status"));
        u.setDelFlag(rs.getString("del_flag"));
        u.setRemark(rs.getString("remark"));
        return u;
    };

    private final JdbcTemplate jdbc;

    public LocalUserService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    public SysUser selectUserById(Long userId) {
        if (userId == null) return null;
        List<SysUser> l = jdbc.query("SELECT " + COLS + " FROM sys_user WHERE user_id = ? AND del_flag = '0'", MAPPER, userId);
        return l.isEmpty() ? null : l.get(0);
    }

    @Override
    public SysUser selectUserByUserName(String userName) {
        if (userName == null) return null;
        List<SysUser> l = jdbc.query("SELECT " + COLS + " FROM sys_user WHERE user_name = ? AND del_flag = '0'", MAPPER, userName);
        return l.isEmpty() ? null : l.get(0);
    }

    @Override
    public List<SysUser> selectUserList(SysUser user) {
        StringBuilder sql = new StringBuilder("SELECT " + COLS + " FROM sys_user WHERE del_flag = '0'");
        List<Object> args = new ArrayList<>();
        if (user != null) {
            if (user.getUserId() != null && user.getUserId() != 0) { sql.append(" AND user_id = ?"); args.add(user.getUserId()); }
            String kw = user.getUserName() != null && !user.getUserName().isEmpty() ? user.getUserName() : user.getNickName();
            if (kw != null && !kw.isEmpty()) { sql.append(" AND (user_name LIKE ? OR nick_name LIKE ?)"); args.add("%" + kw + "%"); args.add("%" + kw + "%"); }
            if (user.getStatus() != null && !user.getStatus().isEmpty()) { sql.append(" AND status = ?"); args.add(user.getStatus()); }
            if (user.getPhonenumber() != null && !user.getPhonenumber().isEmpty()) { sql.append(" AND phonenumber LIKE ?"); args.add("%" + user.getPhonenumber() + "%"); }
        }
        return jdbc.query(sql.toString(), MAPPER, args.toArray());
    }

    @Override
    public List<SysUser> selectUser(SysUsers users) {
        StringBuilder sql = new StringBuilder("SELECT " + COLS + " FROM sys_user WHERE del_flag = '0'");
        List<Object> args = new ArrayList<>();
        if (users != null) {
            if (users.getKeyword() != null && !users.getKeyword().isEmpty()) {
                sql.append(" AND (user_name LIKE ? OR nick_name LIKE ?)");
                args.add("%" + users.getKeyword() + "%"); args.add("%" + users.getKeyword() + "%");
            }
            List<String> ids = users.getUserIds();
            if (ids != null && !ids.isEmpty()) {
                sql.append(" AND user_id IN (").append(String.join(",", java.util.Collections.nCopies(ids.size(), "?"))).append(")");
                for (String id : ids) args.add(Long.valueOf(id));
            }
        }
        return jdbc.query(sql.toString(), MAPPER, args.toArray());
    }
}
