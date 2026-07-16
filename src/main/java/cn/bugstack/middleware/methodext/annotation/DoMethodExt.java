package cn.bugstack.middleware.methodext.annotation;

import java.lang.annotation.*;


/**
 * 方法扩展拦截注解。
 *
 * <p>这个注解标记在需要被治理的业务方法上。方法真正执行前，
 * {@link cn.bugstack.middleware.methodext.DoMethodExtPoint} 会先根据
 * {@link #method()} 找到同一个 Spring Bean 中的扩展判断方法。</p>
 *
 * <p>如果扩展判断方法返回 {@code true}，原业务方法继续执行；
 * 如果返回 {@code false}，原业务方法不会执行，切面会把
 * {@link #returnJson()} 反序列化成原业务方法的返回类型并直接返回。</p>
 *
 * <p>使用约束：</p>
 * <ul>
 *     <li>只能标记在方法上。</li>
 *     <li>扩展判断方法必须和原方法在同一个目标类中。</li>
 *     <li>扩展判断方法必须是 {@code public boolean}。</li>
 *     <li>扩展判断方法的参数类型列表必须和原业务方法完全一致。</li>
 * </ul>
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.METHOD)
public @interface DoMethodExt {

    /**
     * 扩展判断方法名。
     *
     * <p>例如业务方法配置 {@code @DoMethodExt(method = "checkOrder")}，
     * 那么切面会在当前目标类上查找名为 {@code checkOrder} 的 public 方法。
     * 查找时会复用原业务方法的参数类型，所以扩展判断方法需要和原方法保持相同入参。</p>
     *
     * @return 执行原业务方法前要先调用的扩展判断方法名
     */
    String method() default "";

    /**
     * 拦截后的默认返回 JSON。
     *
     * <p>当扩展判断方法返回 {@code false} 时，原业务方法不会执行。
     * 切面会使用 Fastjson 把这里配置的 JSON 字符串转换为原业务方法的返回类型。</p>
     *
     * @return 扩展判断不通过时返回给调用方的 JSON 字符串
     */
    String returnJson() default "";

}
