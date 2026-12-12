package gbench.util.jdbc.function;

import java.util.function.Supplier;

/**
 * 供应函数
 * 
 * @author gbench
 *
 * @param <T> 供应类型
 */
@FunctionalInterface
public interface ExceptionalSupplier<T> {

	/**
	 * 供应产出
	 * 
	 * @return T类型的结果
	 * @throws Exception 异常
	 */
	T get() throws Exception;

	/**
	 * 
	 * @param <V>
	 * @param error_handler
	 * @return
	 */
	@SuppressWarnings("unchecked")
	default <E extends Throwable> ExceptionalSupplier<T> onError(final ExceptionalConsumer<E> error_handler) {
		return () -> {
			T t = null;
			try {
				t = this.get();
			} catch (Throwable e) {
				error_handler.accept((E) e);
				throw e;
			}
			return t;
		};
	}

	/**
	 * 没有异常版本
	 * 
	 * @return
	 */
	default Supplier<T> noexcept() {
		return () -> {
			T ret = null;
			try {
				ret = this.get();
			} catch (Exception e) {
			}
			return ret;
		};
	}
}