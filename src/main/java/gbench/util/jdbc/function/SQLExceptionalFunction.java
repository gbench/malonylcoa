package gbench.util.jdbc.function;

import java.sql.SQLException;
import java.util.function.Function;

/**
 * 带有抛出异常的函数
 *
 * @param <T> 参数类型
 * @param <U> 返回类型
 * @author xuqinghua
 */
public interface SQLExceptionalFunction<T, U> {

	/**
	 * 
	 * @param t
	 * @return
	 * @throws SQLException
	 */
	U apply(final T t) throws SQLException;

	/**
	 * 
	 * @param <V>
	 * @param error_handler
	 * @return
	 */
	default SQLExceptionalFunction<T, U> onError(final ExceptionalConsumer<Exception> error_handler) {
		return t -> {
			U u = null;
			try {
				u = this.apply(t);
			} catch (SQLException e) {
				try {
					error_handler.accept(e);
				} catch (Exception e1) {
					e1.printStackTrace();
				}
				throw e;
			} catch (Exception e) {
				try {
					error_handler.accept(e);
				} catch (Exception e1) {
					e1.printStackTrace();
				}
				throw e;
			}
			return u;
		};
	}

	/**
	 * 
	 * @param <T>
	 * @param <U>
	 * @param efn
	 * @return
	 */
	default Function<T, U> noexcept() {
		return t -> {
			U u = null;
			try {
				u = this.apply(t);
			} catch (Exception e) {
				e.printStackTrace();
			}
			return u;
		};
	}
}