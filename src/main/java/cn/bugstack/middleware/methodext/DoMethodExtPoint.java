package cn.bugstack.middleware.methodext;

import cn.bugstack.middleware.methodext.annotation.DoMethodExt;
import com.alibaba.fastjson.JSON;
import com.sun.tools.javac.code.Attribute;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.Signature;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Pointcut;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;


/**
 * {@link DoMethodExt} 的 AOP 处理器。
 *
 * <p>它负责拦截所有被 {@link DoMethodExt} 标记的业务方法，并在业务方法执行前，
 * 先调用注解中指定的扩展判断方法。这个机制适合把一些开关、灰度、白名单、
 * 参数前置校验等服务治理逻辑从原业务方法中抽出来。</p>
 *
 * <p>整体执行流程：</p>
 * <ol>
 *     <li>Spring AOP 命中带有 {@link DoMethodExt} 注解的方法。</li>
 *     <li>读取注解上的 {@code method}，找到当前目标类中的同名扩展判断方法。</li>
 *     <li>校验扩展判断方法返回类型必须是 primitive {@code boolean}。</li>
 *     <li>用原业务方法的参数调用扩展判断方法。</li>
 *     <li>返回 {@code true} 时继续执行原业务方法。</li>
 *     <li>返回 {@code false} 时跳过原业务方法，并把注解上的 {@code returnJson}
 *     转成原业务方法的返回类型后直接返回。</li>
 * </ol>
 */
@Aspect
@Component
public class DoMethodExtPoint {

    private Logger logger = LoggerFactory.getLogger(DoMethodExtPoint.class);

    /**
     * 切点定义：拦截所有直接标记了 {@link DoMethodExt} 注解的方法。
     *
     * <p>这里使用的是注解切点，而不是按包名、类名或方法名拦截。
     * 所以调用方只需要在具体业务方法上增加 {@code @DoMethodExt}，
     * 该方法就会进入下面的 {@link #doRouter(ProceedingJoinPoint)} 环绕通知。</p>
     */
    @Pointcut("@annotation(cn.bugstack.middleware.methodext.annotation.DoMethodExt)")
    public void aopPoint() {
    }

    /**
     * 环绕通知：在原业务方法执行前先执行扩展判断方法。
     *
     * @param jp 当前被拦截的方法调用，里面包含目标对象、方法签名和实参
     * @return 扩展判断通过时返回原业务方法结果；不通过时返回注解配置的默认 JSON 结果
     * @throws Throwable 原业务方法、反射调用或 JSON 转换过程中抛出的异常
     */
    @Around("aopPoint()")
    public Object doRouter(ProceedingJoinPoint jp) throws Throwable {
        // 获取当前被拦截的原业务方法。后续要从这个方法上读取 @DoMethodExt 注解。
        Method method = getMethod(jp);
        DoMethodExt doMethodExt = method.getAnnotation(DoMethodExt.class);

        // 读取注解中配置的扩展判断方法名，例如 method = "checkOrder"。
        String methodName = doMethodExt.method();

        /*
         * 在当前目标类中查找扩展判断方法。
         *
         * 这里使用 method.getParameterTypes() 作为参数类型列表，意味着：
         * 1. 扩展判断方法必须和原业务方法参数类型完全一致；
         * 2. getMethod 只能找到 public 方法，private/protected/package-private 方法都找不到；
         * 3. 如果方法名写错或参数不一致，会抛出 NoSuchMethodException。
         */
        Method methodExt = getClass(jp).getMethod(methodName, method.getParameterTypes());
        Class<?> returnType = methodExt.getReturnType();

        // 扩展判断方法必须返回 primitive boolean。当前实现不会接受 java.lang.Boolean。
        if (!returnType.getName().equals("boolean")) {
            throw new RuntimeException("annotation @DoMethodExt set method：" + methodName + " returnType is not boolean");
        }

        /*
         * 使用原业务方法的实参调用扩展判断方法。
         *
         * jp.getThis() 是当前 AOP 代理对象；
         * 注意：当前实现用目标类 Method 去 invoke 代理对象，在 CGLIB 代理场景通常可以工作，
         * 如果使用 JDK 动态代理且代理对象不是目标类实例，这里可能会失败。
         * jp.getArgs() 是本次调用原业务方法时传入的参数值。
         */
        boolean invoke = (boolean) methodExt.invoke(jp.getThis(), jp.getArgs());

        /*
         * true：放行，继续执行原业务方法；
         * false：拦截，跳过原业务方法，把 returnJson 转成原业务方法的返回类型。
         */
        return invoke ? jp.proceed() : JSON.parseObject(doMethodExt.returnJson(), method.getReturnType());
    }

    /**
     * 根据 AOP 调用上下文获取当前真正被拦截的业务方法。
     *
     * <p>MethodSignature 可以拿到方法名和参数类型；再到目标类上通过反射查找 Method，
     * 是为了读取目标方法上的 {@link DoMethodExt} 注解。</p>
     *
     * @param jp 当前切面连接点
     * @return 当前被拦截的目标方法
     * @throws NoSuchMethodException 目标类上找不到对应 public 方法时抛出
     */
    private Method getMethod(JoinPoint jp) throws NoSuchMethodException {
        return  ((MethodSignature)jp.getSignature()).getMethod();
    }

    /**
     * 获取当前被代理的目标类。
     *
     * <p>扩展判断方法会从这个目标类上查找，因此当前实现要求扩展判断方法
     * 和被 {@link DoMethodExt} 标记的业务方法写在同一个类里。</p>
     *
     * @param jp 当前切面连接点
     * @return 当前调用对应的目标对象类型
     * @throws NoSuchMethodException 当前方法签名保留该异常是为了和调用方已有异常声明保持一致
     */
    private Class<? extends Object> getClass(JoinPoint jp) throws NoSuchMethodException {
        return jp.getTarget().getClass();
    }

}
