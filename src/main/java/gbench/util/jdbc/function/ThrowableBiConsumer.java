package gbench.util.jdbc.function;

import java.util.function.BiConsumer;

/**
 *
 * @author gbench accept 返回 false终止遍历
 * @param <T> 输入参数1类型 用在 traverse_throws T类型就是节点类型
 * @param <U> 输入参数2的类型 用在 traverse_throws U类型就是当前节点所在阶层的数值的类型那个
 */
public interface ThrowableBiConsumer<T, U> {
	/**
	 * 
	 * @param t 第一参数
	 * @param u 第二参数
	 * @return 执行结果状态
	 * @throws Exception 一场
	 */
	boolean accept(final T t, final U u) throws Exception;

	/**
	 * 
	 * @param <V>
	 * @param error_handler
	 * @return
	 */
	@SuppressWarnings("unchecked")
	default <E extends Throwable> ExceptionalBiConsumer<T, U> onError(final ExceptionalConsumer<E> error_handler) {
		return (t, u) -> {
			try {
				this.accept(t, u);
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
	default BiConsumer<T, U> noexcept() {
		return (t, u) -> {
			try {
				this.accept(t, u);
			} catch (Throwable e) {
				e.printStackTrace();
			}
		};
	}
}