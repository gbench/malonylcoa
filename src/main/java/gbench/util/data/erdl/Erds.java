package gbench.util.data.erdl;

/**
 * 
 */
public class Erds {

	/**
	 * 
	 * @param erdesc erd描述
	 * @return IErd
	 */
	IErd of(final String erdesc) {
		final var erdl = new ErdlEngine();
		return erdl.compile(erdesc);
	}
}
