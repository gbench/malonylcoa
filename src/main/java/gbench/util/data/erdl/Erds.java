package gbench.util.data.erdl;

/**
 * ERD 辅助图
 */
public class Erds {

	/**
	 * 生成ERD模型
	 * 
	 * @param erdesc erd描述
	 * @return IErd
	 */
	public static IErd of(final String erdesc) {
		final var erdl = new ErdlEngine();
		return erdl.compile(erdesc);
	}
}
