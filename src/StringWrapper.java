public class StringWrapper
{
	protected String content;
	protected int position;

//#REUSE{
	public StringWrapper() {}
//#}REUSE{
//#REUSE:	public StringWrapper(String text) {
//#REUSE:		content = text;
//#REUSE:	}
//#REUSE}

//#REUSE{
	public void setText(String text) {
		content = text;
		position = 0;
	}
//#REUSE}

	public int next() {
		if (++position < content.length()) {
			return content.charAt(position);
		} else {
			return -1;
		}
	}

//#!LIMIT{
//#LIMIT:	public int getOffset() {
//#LIMIT:		return position;
//#LIMIT:	}
//#LIMIT:
//#LIMIT:	public void setOffset(int offset) {
//#LIMIT:		position = offset;
//#LIMIT:	}
//#LIMIT:
//#LIMIT:	public int at(int offset) {
//#LIMIT:		if (offset < content.length()) {
//#LIMIT:			return content.charAt(offset);
//#LIMIT:		} else {
//#LIMIT:			return -1;
//#LIMIT:		}
//#LIMIT:	}
//#LIMIT:
//#LIMIT:	public String substring(int start) {
//#LIMIT:		return content.substring(start, position);
//#LIMIT:	}
//#}LIMIT{
	public void reset() {
		position = 0;
	}
//#LIMIT}
}
