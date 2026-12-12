package gbench.util.jdbc.function;

import java.util.function.Consumer;

/**
 * 可以抛出异常的消费函数
 * 
 * @author gbench
 *
 * @param <T> 源数据类型
 */
@FunctionalInterface
public interface ExceptionalConsumer<T> {

	/**
	 * 数据消费函数
	 * 
	 * @param t 函数参数
	 * @throws Exception 异常
	 */
	void accept(final T t) throws Exception;

	/**
	 * 
	 * @param <V>
	 * @param error_handler
	 * @return
	 */
	@SuppressWarnings("unchecked")
	default <E extends Throwable> ExceptionalConsumer<T> onError(final ExceptionalConsumer<E> error_handler) {
		return t -> {
			try {
				this.accept(t);
			} catch (Throwable e) {
				error_handler.accept((E) e);
				throw e;
			}
		};
	}

	/**
	 * 没有异常版本
	 * 
	 * @return
	 */
	default Consumer<T> noexcept() {
		return t -> {
			try {
				this.accept(t);
			} catch (Exception e) {
				e.printStackTrace();
			}
		};
	}
}