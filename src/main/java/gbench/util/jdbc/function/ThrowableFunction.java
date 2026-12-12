package gbench.util.jdbc.function;

import java.util.function.Function;

/**
 * 带有抛出异常的函数
 *
 * @param <T> 参数类型
 * @param <U> 返回类型
 * @author xuqinghua
 */
public interface ThrowableFunction<T, U> {

	/**
	 * 
	 * @param t
	 * @return
	 * @throws Throwable
	 */
	U apply(final T t) throws Throwable;

	/**
	 * 
	 * @param <V>
	 * @param error_handler
	 * @return
	 */
	@SuppressWarnings("unchecked")
	default <E extends Throwable> ThrowableFunction<T, U> onError(final ExceptionalConsumer<E> error_handler) {
		return t -> {
			U u = null;
			try {
				u = this.apply(t);
			} catch (Throwable e) {
				error_handler.accept((E) e);
				throw e;
			}
			return u;
		};
	}

	/**
	 * 没有异常版本
	 * 
	 * @return
	 */
	default Function<T, U> noexcept() {
		return t -> {
			U u = null;
			try {
				u = this.apply(t);
			} catch (Throwable e) {
				e.printStackTrace();
			}
			return u;
		};
	}
}