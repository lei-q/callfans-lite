//package cn.callfans.mobile.server.config.filter;
//
//import cn.callfans.commons.core.domain.model.LoginUser;
//import cn.callfans.commons.exception.GlobalErrorCodeConstants;
//import cn.callfans.commons.exception.ServiceException;
//import lombok.extern.slf4j.Slf4j;
//import org.apache.dubbo.common.constants.CommonConstants;
//import org.apache.dubbo.common.extension.Activate;
//import org.apache.dubbo.common.logger.Logger;
//import org.apache.dubbo.common.logger.LoggerFactory;
//import org.apache.dubbo.common.utils.ReflectUtils;
//import org.apache.dubbo.common.utils.StringUtils;
//import org.apache.dubbo.rpc.*;
//import org.apache.dubbo.rpc.service.GenericService;
//import org.springframework.util.CollectionUtils;
//
//import javax.validation.ConstraintViolation;
//import javax.validation.ConstraintViolationException;
//import java.lang.reflect.Method;
//
//@Slf4j
//@Activate(group = CommonConstants.PROVIDER)
//public class DubboExceptionFilter extends ListenableFilter {
//
//    public DubboExceptionFilter() {
//        super.listener = new ExceptionListenerX();
//    }
//
//    @Override
//    public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
//        if (!CollectionUtils.isEmpty(RpcContext.getContext().getObjectAttachments())) {
//            String jsonStr = RpcContext.getContext().getAttachment(LoginUser.class.getName());
//            log.info("DubboProviderFilter get dubbo RpcContext is : {}", jsonStr);
//        }
//        return invoker.invoke(invocation);
//    }
//
//    static class ExceptionListenerX extends ExceptionListener {
//
//        @Override
//        public void onResponse(Result appResponse, Invoker<?> invoker, Invocation invocation) {
//            // 发生异常，并且非泛化调用
//            if (appResponse.hasException() && GenericService.class != invoker.getInterface()) {
//                Throwable exception = appResponse.getException();
//                // <1> 如果是 ServiceException 异常，直接返回
//                if (exception instanceof ServiceException) {
//                    return;
//                }
//                // <2> 如果是参数校验的 ConstraintViolationException 异常，则封装返回
//                if (exception instanceof ConstraintViolationException) {
//                    appResponse.setException(this.handleConstraintViolationException((ConstraintViolationException) exception));
//                    return;
//                }
//            }
//            // <3> 其它情况，继续使用父类处理
//            super.onResponse(appResponse, invoker, invocation);
//        }
//
//        // 将 ConstraintViolationException 转换成 ServiceException
//        private ServiceException handleConstraintViolationException(ConstraintViolationException ex) {
//            // 拼接错误
//            StringBuilder detailMessage = new StringBuilder();
//            for (ConstraintViolation<?> constraintViolation : ex.getConstraintViolations()) {
//                // 使用 ; 分隔多个错误
//                if (detailMessage.length() > 0) {
//                    detailMessage.append(";");
//                }
//                // 拼接内容到其中
//                detailMessage.append(constraintViolation.getMessage());
//            }
//            // 返回异常
//            return new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, detailMessage.toString());
//        }
//
//    }
//
//    static class ExceptionListener implements Listener {
//
//        private Logger logger = LoggerFactory.getLogger(ExceptionListener.class);
//
//        @Override
//        public void onResponse(Result appResponse, Invoker<?> invoker, Invocation invocation) {
//            if (appResponse.hasException() && GenericService.class != invoker.getInterface()) {
//                try {
//                    Throwable exception = appResponse.getException();
//
//                    // directly throw if it's checked exception
//                    if (!(exception instanceof RuntimeException) && (exception instanceof Exception)) {
//                        return;
//                    }
//                    // directly throw if the exception appears in the signature
//                    try {
//                        Method method = invoker.getInterface().getMethod(invocation.getMethodName(), invocation.getParameterTypes());
//                        Class<?>[] exceptionClassses = method.getExceptionTypes();
//                        for (Class<?> exceptionClass : exceptionClassses) {
//                            if (exception.getClass().equals(exceptionClass)) {
//                                return;
//                            }
//                        }
//                    } catch (NoSuchMethodException e) {
//                        return;
//                    }
//
//                    // for the exception not found in method's signature, print ERROR message in server's log.
//                    logger.error("Got unchecked and undeclared exception which called by " + RpcContext.getContext().getRemoteHost() + ". service: " + invoker.getInterface().getName() + ", method: " + invocation.getMethodName() + ", exception: " + exception.getClass().getName() + ": " + exception.getMessage(), exception);
//
//                    // directly throw if exception class and interface class are in the same jar file.
//                    String serviceFile = ReflectUtils.getCodeBase(invoker.getInterface());
//                    String exceptionFile = ReflectUtils.getCodeBase(exception.getClass());
//                    if (serviceFile == null || exceptionFile == null || serviceFile.equals(exceptionFile)) {
//                        return;
//                    }
//                    // directly throw if it's JDK exception
//                    String className = exception.getClass().getName();
//                    if (className.startsWith("java.") || className.startsWith("javax.")) {
//                        return;
//                    }
//                    // directly throw if it's dubbo exception
//                    if (exception instanceof RpcException) {
//                        return;
//                    }
//
//                    // otherwise, wrap with RuntimeException and throw back to the client
//                    appResponse.setException(new RuntimeException(StringUtils.toString(exception)));
//                    return;
//                } catch (Throwable e) {
//                    logger.warn("Fail to ExceptionFilter when called by " + RpcContext.getContext().getRemoteHost() + ". service: " + invoker.getInterface().getName() + ", method: " + invocation.getMethodName() + ", exception: " + e.getClass().getName() + ": " + e.getMessage(), e);
//                    return;
//                }
//            }
//        }
//
//        @Override
//        public void onError(Throwable e, Invoker<?> invoker, Invocation invocation) {
//            logger.error("Got unchecked and undeclared exception which called by " + RpcContext.getContext().getRemoteHost() + ". service: " + invoker.getInterface().getName() + ", method: " + invocation.getMethodName() + ", exception: " + e.getClass().getName() + ": " + e.getMessage(), e);
//        }
//
//        // For test purpose
//        public void setLogger(Logger logger) {
//            this.logger = logger;
//        }
//    }
//
//}
