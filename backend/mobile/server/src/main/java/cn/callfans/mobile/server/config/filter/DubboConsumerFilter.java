//package cn.callfans.mobile.server.config.filter;
//
//import cn.callfans.commons.core.domain.model.LoginUser;
//import cn.callfans.commons.utils.bean.json.JsonUtils;
//import cn.callfans.skeleton.framework.security.core.util.SecurityFrameworkUtils;
//import lombok.extern.slf4j.Slf4j;
//import org.apache.dubbo.common.constants.CommonConstants;
//import org.apache.dubbo.common.extension.Activate;
//import org.apache.dubbo.rpc.*;
//import org.springframework.util.CollectionUtils;
//import org.springframework.util.StringUtils;
//
//@Slf4j
//@Activate(group = CommonConstants.CONSUMER)
//public class DubboConsumerFilter implements Filter {
//
//    @Override
//    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
//        LoginUser user = SecurityFrameworkUtils.getLoginUser();
//        try {
//            // 服务端从dubbo上下文中取出rpcContext信息
//            String jsonStr = null;
//            if (!CollectionUtils.isEmpty(RpcContext.getContext().getObjectAttachments())) {
//                jsonStr = RpcContext.getContext().getAttachment(LoginUser.class.getName());
//            }
//            // 获取不到rpcContext信息，则手动塞入
//            if (StringUtils.isEmpty(jsonStr)) {
//                RpcContext.getContext().setAttachment(LoginUser.class.getName(), JsonUtils.toJsonString(user));
//            }
//        } catch (Exception e) {
//            log.error("Exception in process DubboConsumerFilter" ,e);
//        }
//        return invoker.invoke(invocation);
//    }
//
//}
