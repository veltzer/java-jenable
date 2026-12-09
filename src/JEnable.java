/*
 * Copyright (c) 2000-2001 Sosnoski Software Solutions, Inc.
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING
 * FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS
 * IN THE SOFTWARE.
 */

import java.io.*;
import java.util.*;

/**
 * Source configuration processor program. This program processes a set of Java
 * source files (or standard input to standard output, if no source files are
 * specified), scanning for configuration control lines. A control line is a
 * line that starts with "//#token*" (valid only as the first line of a
 * file), "//#token{" (beginning an option block), "//#}token{" (inverting an
 * option block), or "//#token} (closing an option block). The first two formats
 * also allow a '!' immediately before the token in order to invert the token
 * state.<p>
 *
 * The token strings to be processed are specified on the command line as
 * either enabled or disabled. See the program documentation for more details
 * of the command line options and usage.<p>
 *
 * Nested option blocks are allowed, but overlapping option blocks are an
 * error. In order to ensure proper processing of nested option blocks, the
 * user should generally specify <b>every</b> token used for the nested blocks
 * as either enabled or disabled if <b>any</b> of them are either enabled or
 * disabled. It is an error if an indeterminant beginning of block token (one
 * with a token which is not on either list) is immediately contained within
 * a block with an enabled token. In other words, the case:
 * <pre>
 *   //#a{
 *   //#b{
 *   //#c{
 *	 //#c}
 *	 //#b}
 *	 //#a}
 * </pre>
 * gives an error if "a" is on the enabled list and "b" is not on either list,
 * or if "a" is not on the disabled list, "b" is on the enabled list,  and "c"
 * is not on either list.
 *
 * @author Dennis M. Sosnoski
 * @version 0.9
 */

public class JEnable
{
	/** Lead text for option token. */
	protected static final String OPTION_LEAD = "//#";
	/** Length of lead text for option token. */
	protected static final int LEAD_LENGTH = OPTION_LEAD.length();

	/** Size of buffer used to copy file. */
	protected static final int COPY_BUFFER_SIZE = 4096;

	/** Return code for not an option line. */
	protected static final int NOT_OPTION = 0;
	/** Return code for file option line. */
	protected static final int FILE_OPTION = 1;
	/** Return code for block start option line. */
	protected static final int BLOCK_START_OPTION = 2;
	/** Return code for block else option line. */
	protected static final int BLOCK_ELSE_OPTION = 3;
	/** Return code for block end option line. */
	protected static final int BLOCK_END_OPTION = 4;
	/** Return code for block comment option line. */
	protected static final int BLOCK_COMMENT_OPTION = 5;

	/** Error text for file option not on first line. */
	protected static final String FILE_OPTION_ERR =
		"file option token must be first line of file";
	/** Error text for token nested within block for same token. */
	protected static final String NESTED_SAME_ERR =
		"block option start cannot be nested within block with same token";
	/** Error text for indeterminant token nested in enabled block. */
	protected static final String INDETERM_ERR =
		"block option token within enabled block must be enabled or disabled";
	/** Error text for block end token not matching block start token. */
	protected static final String UNBALANCED_ERR =
		"block option end without matching start";
	/** Error text for block else token not matching block start token. */
	protected static final String BADELSE_ERR =
		"block option else without matching start";
	/** Error text for end of file with open block. */
	protected static final String UNCLOSED_ERR =
		"end of file with open block";
	/** Error text for unknown option token type. */
	protected static final String UNKNOWN_OPTION_ERR =
		"unknown option line type";
	/** Error text for file option line with unknown file extension. */
	protected static final String EXTENSION_ERR =
		"unknown file option line extension";
	/** Error text for unable to rename file to backup directory. */
	protected static final String BACKUP_DIR_ERR =
		"unable to create backup directory";
	/** Error text for unable to delete old backup file. */
	protected static final String OLD_BACKUP_ERR =
		"unable to delete old backup file";
	/** Error text for unable to rename file within directory. */
	protected static final String BACKUP_FILE_ERR =
		"unable to rename file for backup";
	/** Error text for unable to delete original file. */
	protected static final String DELETE_ERR =
		"unable to delete input file";
	/** Error text for unable to rename original file. */
	protected static final String RENAME_ERR =
		"unable to rename source file";
	/** Error text for unable to rename temp file. */
	protected static final String TEMP_RENAME_ERR =
		"unable to rename temp file";
	/** Error text for unable to delete temporary file. */
	protected static final String TEMP_DELETE_ERR =
		"unable to delete temporary output file";
	/** Error text for unable to change file modify timestamp. */
	protected static final String STAMP_ERR =
		"unable to change file modify timestamp";
	/** Error text for token in both sets. */
	protected static final String DUAL_USE_ERR =
		"Same token cannot be both enabled and disabled";

	/** Preserve timestamp on modified files flag. */
	protected boolean keepStamp;

	/** Mark backup file with tilde flag. */
	protected boolean markBackup;

	/** List modified files flag. */
	protected boolean listModified;

	/** List all files processed flag. */
	protected boolean listProcessed;

	/** List file summary by path flag. */
	protected boolean listSummary;

	/** Backup root path (null if not backing up). */
	protected File backupDir;

	/** Map for enabled tokens (values same as keys). */
	protected Hashtable<String, String> enabledTokens;

	/** Map for disabled tokens (values same as keys). */
	protected Hashtable<String, String> disabledTokens;

	/** Number of files matched. */
	protected int matchedCount;

	/** Number of files modified. */
	protected int modifiedCount;

	/** Current option token, set by check method. */
	private String currentToken;

	/** Inverted token flag, set by check method. */
	private boolean tokenInverted;

	/** Offset past end of token in line, set by check method. */
	private int endOffset;

	/**
	 * Constructor.
	 *
	 * @param keep preserve timestamp on modified files flag
	 * @param mark mark backup files with tilde flag
	 * @param mods list modified files flag
	 * @param quiet do not list file summaries by path flag
	 * @param verbose list all files processed flag
	 * @param backup root back for backup directory tree (<code>null</code> if
	 * no backups)
	 * @param enabled map of enabled tokens
	 * @param disabled map of disabled tokens
	 */

	protected JEnable(boolean keep, boolean mark, boolean mods, boolean quiet,
		boolean verbose, File backup, Hashtable<String, String> enabled, Hashtable<String, String> disabled) {
		keepStamp = keep;
		markBackup = mark;
		listModified = mods;
		listProcessed = verbose;
		listSummary = !quiet;
		backupDir = backup;
		enabledTokens = enabled;
		disabledTokens = disabled;
	}

	/**
	 * Checks for valid first character of token. The first character must be
	 * an alpha or underscore.
	 *
	 * @param chr character to be validated
	 * @return <code>true</code> if valid first character, <code>false</code>
	 * if not
	 */

	protected static boolean isTokenLeadChar(char chr) {
		return (chr >= 'a' && chr <= 'z') || (chr >= 'A' && chr <= 'Z') ||
			chr == '_';
	}

	/**
	 * Checks for valid body character of token. All body characters must be
	 * an alpha, digits, or underscore.
	 *
	 * @param chr character to be validated
	 * @return <code>true</code> if valid body character, <code>false</code>
	 * if not
	 */

	protected static boolean isTokenBodyChar(char chr) {
		return (chr >= 'a' && chr <= 'z') || (chr >= 'A' && chr <= 'Z') ||
			chr == '_' || (chr >= '0' && chr <= '9');
	}

	/**
	 * Convenience method for generating an error report exception.
	 *
	 * @param lnum line number within file
	 * @param line source line to check for option
	 * @param msg error message text
	 * @throws IOException wrapping the error information
	 */

	protected void throwError(int lnum, String line, String msg)
		throws IOException {
		throw new IOException("Error on input line " + lnum + ", " +
			msg + ":\n" + line);
	}

	/**
	 * Check if line is an option. Returns a code for the option line type
	 * (or "not an option line"), with the actual token from the line stored
	 * in the instance variable. Ugly technique, but the only easy way to
	 * return multiple results without using another class.
	 *
	 * @param lnum line number within file (used for error reporting)
	 * @param line source line to check for option
	 * @return return code for option line type
	 * @throws IOException on option line error
	 */

	protected int checkOptionLine(int lnum, String line) throws IOException {

		// check if line is a candidate for option token
		currentToken = null;
		tokenInverted = false;
		endOffset = 0;
		if (line.length() <= LEAD_LENGTH || !line.startsWith(OPTION_LEAD)) {
			return NOT_OPTION;
		}

		// check for special leading character before token
		int offset = LEAD_LENGTH;
		char lead = line.charAt(offset);
		if (lead == '!' || lead == '}') {
			offset++;
		} else {
			lead = 0;
		}

		// make sure a valid token start character follows
		int start = offset;
		if (!isTokenLeadChar(line.charAt(start))) {
			return NOT_OPTION;
		}

		// parse the token characters
		int scan = LEAD_LENGTH+1;
		while (scan < line.length()) {
			char chr = line.charAt(scan++);
			if (!isTokenBodyChar(chr)) {

				// token found, classify and set type
				currentToken = line.substring(start, scan-1);
				endOffset = scan;
				return classifyOption(lnum, line, chr, lead);
			}
		}
		return NOT_OPTION;
	}

	/**
	 * Classifies an option line by the character that ends its token.
	 *
	 * @param lnum line number within file (used for error reporting)
	 * @param line source line of the option
	 * @param chr character ending the token
	 * @param lead special character before the token (0 if none)
	 * @return return code for option line type
	 * @throws IOException on option line error
	 */

	private int classifyOption(int lnum, String line, char chr, char lead)
		throws IOException {
		int type = NOT_OPTION;
		switch (chr) {

			case '*':

				// file option, inverted token is only variation
				type = FILE_OPTION;
				if (lead == '!') {
					tokenInverted = true;
				} else {
					rejectLead(lnum, line, lead);
				}
				break;

			case '{':

				// block start option, check variations
				if (lead == '}') {
					type = BLOCK_ELSE_OPTION;
				} else {
					tokenInverted = lead == '!';
					type = BLOCK_START_OPTION;
				}
				break;

			case '}':

				// block end option, no variations allowed
				type = BLOCK_END_OPTION;
				rejectLead(lnum, line, lead);
				break;

			case ':':

				// block comment option, no variations allowed
				type = BLOCK_COMMENT_OPTION;
				rejectLead(lnum, line, lead);
				break;

			default:

				// no idea what this is supposed to be
				throwError(lnum, line, UNKNOWN_OPTION_ERR);
				break;

		}
		return type;
	}

	/**
	 * Signals an error if an option line has a special leading character
	 * where none is allowed.
	 *
	 * @param lnum line number within file (used for error reporting)
	 * @param line source line of the option
	 * @param lead special character before the token (0 if none)
	 * @throws IOException if there is a leading character
	 */

	private void rejectLead(int lnum, String line, char lead)
		throws IOException {
		if (lead != 0) {
			throwError(lnum, line, UNKNOWN_OPTION_ERR);
		}
	}

	/**
	 * Processes source options for a text stream. If an error occurs in
	 * processing, this generates an <code>IOException</code> with the error
	 * information (including input line number).
	 *
	 * @param in input reader for source data
	 * @param lead first line of file (previously read for checking file enable
	 * or disable)
	 * @param out output writer for modified source data
	 * @return <code>true</code> if source modified, <code>false</code> if not
	 */

	protected boolean processStream(BufferedReader in, String lead,
		BufferedWriter out) throws IOException {

		// initialize state information
		Stack<String> enables = new Stack<String>();
		Stack<String> nests = new Stack<String>();
		String disable = null;
		boolean changed = false;

		// basic file line copy loop
		String line = lead;
		int lnum = 1;
		while (line != null) {

			// process based on option type
			boolean option = true;
			int type = checkOptionLine(lnum, line);
			switch (type) {

				case NOT_OPTION:
					option = false;
					break;

				case FILE_OPTION:

					// file option processed outside, but must be first line
					if (lnum > 1) {
						throwError(lnum, line, FILE_OPTION_ERR);
					}
					break;

				case BLOCK_START_OPTION:
					disable = startBlock(lnum, line, nests, enables, disable);
					break;

				case BLOCK_ELSE_OPTION:
					disable = elseBlock(lnum, line, nests, enables, disable);
					break;

				case BLOCK_END_OPTION:
					disable = endBlock(lnum, line, nests, enables, disable);
					break;

				case BLOCK_COMMENT_OPTION:

					// disabled line option, check if clearing
					if ((disable != null && !disable.equals(currentToken)) ||
						(disable == null && enables.contains(currentToken))) {

						// clear disabled line option
						line = line.substring(endOffset);
						option = false;
						changed = true;
					}
					break;

				default:
					throwError(lnum, line, UNKNOWN_OPTION_ERR);
			}

			// check for disabling lines
			if (!option && disable != null) {

				// change line to disabled state
				line = OPTION_LEAD + disable + ':' + line;
				changed = true;
			}

			// write (possibly modified) line to output
			out.write(line);
			out.newLine();

			// read next line of input
			line = in.readLine();
			lnum++;

		}

		// check for valid end state
		if (nests.size() > 0) {
			throwError(lnum, nests.pop(), UNCLOSED_ERR);
		}
		out.flush();
		return changed;
	}

	/**
	 * Handles a block start option line.
	 *
	 * @param lnum line number within file (used for error reporting)
	 * @param line source line of the option
	 * @param nests stack of open blocks
	 * @param enables stack of enabled blocks
	 * @param disable token of the disabling block (<code>null</code> if none)
	 * @return token of the disabling block after this line
	 * @throws IOException on option line error
	 */

	private String startBlock(int lnum, String line, Stack<String> nests,
		Stack<String> enables, String disable) throws IOException {

		// option block start token, must not be duplicated
		if (nests.indexOf(currentToken) >= 0) {
			throwError(lnum, line, NESTED_SAME_ERR);
			return disable;
		}

		// push to nesting stack and check if we're handling
		nests.push(currentToken);
		if (disable != null) {
			return disable;
		}

		// see if we know about this token
		boolean on = enabledTokens.containsKey(currentToken);
		boolean off = disabledTokens.containsKey(currentToken);

		// swap flags if inverted token
		if (tokenInverted) {
			boolean hold = on;
			on = off;
			off = hold;
		}

		// handle start of block
		if (off) {

			// set disabling option
			return currentToken;

		} else if (on) {

			// stack enabled option
			enables.push(currentToken);

		} else if (!enables.empty()) {

			// error if unknown inside enable
			throwError(lnum, line, INDETERM_ERR);
		}
		return disable;
	}

	/**
	 * Handles a block else option line.
	 *
	 * @param lnum line number within file (used for error reporting)
	 * @param line source line of the option
	 * @param nests stack of open blocks
	 * @param enables stack of enabled blocks
	 * @param disable token of the disabling block (<code>null</code> if none)
	 * @return token of the disabling block after this line
	 * @throws IOException on option line error
	 */

	private String elseBlock(int lnum, String line, Stack<String> nests,
		Stack<String> enables, String disable) throws IOException {

		// option block else, must match top of nesting stack
		if (nests.empty() || !nests.peek().equals(currentToken)) {
			throwError(lnum, line, BADELSE_ERR);
			return disable;
		}

		// reverse current state, if known
		if (disable == null) {

			// enabled state, check if top of stack
			if (!enables.empty() && enables.peek().equals(currentToken)) {

				// flip to disable state
				enables.pop();
				return currentToken;
			}

		} else if (disable.equals(currentToken)) {

			// flip to enable state
			enables.push(currentToken);
			return null;
		}
		return disable;
	}

	/**
	 * Handles a block end option line.
	 *
	 * @param lnum line number within file (used for error reporting)
	 * @param line source line of the option
	 * @param nests stack of open blocks
	 * @param enables stack of enabled blocks
	 * @param disable token of the disabling block (<code>null</code> if none)
	 * @return token of the disabling block after this line
	 * @throws IOException on option line error
	 */

	private String endBlock(int lnum, String line, Stack<String> nests,
		Stack<String> enables, String disable) throws IOException {

		// option block end, must match top of nesting stack
		if (nests.empty() || !nests.peek().equals(currentToken)) {
			throwError(lnum, line, UNBALANCED_ERR);
			return disable;
		}

		// remove from nesting stack and check state
		nests.pop();
		if (disable == null) {

			// enabled state, check if top of stack
			if (!enables.empty() && enables.peek().equals(currentToken)) {
				enables.pop();
			}

		} else if (disable.equals(currentToken)) {
			return null;
		}
		return disable;
	}

	/**
	 * Processes source options for a file. Starts by checking the first line
	 * of the file for a file option and processing that. If, after processing
	 * the file option, the file has a ".java" extension, it is processed for
	 * other option lines.<p>
	 *
	 * This saves the output to a temporary file, then if processing is
	 * completed successfully first renames or moves the original file (if
	 * backup has been requested), or deletes it (if backup not requested),
	 * and then renames the temporary file to the original file name.<p>
	 *
	 * Processing errors are printed to <code>System.err</code>, and any
	 * results are discarded without being saved.
	 *
	 * @param file source file to be processed
	 * @return <code>true</code> if source modified, <code>false</code> if not
	 */

	protected boolean processFile(File file) {
		File temp = null;
		try {

			// set up basic information
			String name = file.getName();
			String dir = file.getParent();
			int split = name.lastIndexOf('.');
			String ext = (split >= 0) ? name.substring(split+1) : "";
			String toext = ext;
			long stamp = keepStamp ? file.lastModified() : 0;
			File target = file;

			// check first line for file option
			BufferedReader in = new BufferedReader(new FileReader(file));
			String line = in.readLine();
			int type = checkOptionLine(1, line);
			if (type == FILE_OPTION) {

				// make sure we have one of the extensions we know about
				if (!ext.equals("java") && !ext.equals("javx")) {
					throw new IOException(EXTENSION_ERR);
				}

				// set "to" extension based on option setting
				toext = targetExtension(ext);

				// generate new target file name if different extension
				if (!toext.equals(ext)) {
					split = name.indexOf('.');
					name = name.substring(0, split) + '.' + toext;
					target = new File(dir, name);
				}

			}

			// check if extension valid for processing
			boolean changed = false;
			if (!toext.equals("javx")) {

				// set up output to temporary file in same directory
				temp = File.createTempFile("sop", null, file.getParentFile());
				BufferedWriter out = new BufferedWriter(new FileWriter(temp));

				// process the file for changes
				changed = processStream(in, line, out);
				in.close();
				out.close();
				if (changed) {
					saveChanges(file, new File(dir, name+'~'), target, temp,
						stamp);
				} else {
					changed = discardOutput(file, target, temp, stamp,
						!toext.equals(ext));
				}

			} else if (!toext.equals(ext)) {

				// just rename file for file option result
				in.close();
				renameToTarget(file, target, stamp);
				changed = true;

			}

			// check file listing
			if (changed && (listProcessed || listModified)) {
				System.out.println("  modified file " + file.getPath());
			} else if (listProcessed) {
				System.out.println("  checked file " + file.getPath());
			}
			return changed;

		} catch (IOException ex) {

			// report error
			System.err.println("Error processing " + file.getPath());
			System.err.println(ex.getMessage());

			// discard temporary output file
			if (temp != null) {
				try {
					temp.delete();
				} catch (SecurityException cleanupError) {
					// the failure reported is the one above, not this cleanup
				}
			}
			return false;

		}
	}

	/**
	 * Determines the extension a file gets from its file option.
	 *
	 * @param ext current file extension
	 * @return extension after applying the file option
	 */

	private String targetExtension(String ext) {
		if (enabledTokens.contains(currentToken)) {
			return tokenInverted ? "javx" : "java";
		}
		if (disabledTokens.contains(currentToken)) {
			return tokenInverted ? "java" : "javx";
		}
		return ext;
	}

	/**
	 * Renames a file to its target name, optionally keeping the timestamp.
	 *
	 * @param file file to rename
	 * @param target new file name
	 * @param stamp timestamp to restore if keeping timestamps
	 * @throws IOException on rename or timestamp error
	 */

	private void renameToTarget(File file, File target, long stamp)
		throws IOException {
		if (!file.renameTo(target)) {
			throw new IOException(RENAME_ERR);
		}
		if (keepStamp && !target.setLastModified(stamp)) {
			throw new IOException(STAMP_ERR);
		}
	}

	/**
	 * Discards the temporary output of an unchanged file, renaming the file
	 * itself if the file option changed its extension.
	 *
	 * @param file original file
	 * @param target new file name
	 * @param temp temporary output file to delete
	 * @param stamp timestamp to restore if keeping timestamps
	 * @param rename rename flag, set if the extension changed
	 * @return <code>true</code> if the file was renamed, <code>false</code>
	 * if not
	 * @throws IOException on delete, rename or timestamp error
	 */

	private boolean discardOutput(File file, File target, File temp,
		long stamp, boolean rename) throws IOException {

		// just discard the temporary output file
		if (!temp.delete()) {
			throw new IOException(TEMP_DELETE_ERR);
		}

		// check if file needs to be renamed
		if (rename) {

			// just rename file for file option result
			renameToTarget(file, target, stamp);
		}
		return rename;
	}

	/**
	 * Replaces a file with its modified temporary output, handling backups.
	 *
	 * @param file original file
	 * @param tilde name for the tilde backup file
	 * @param target new file name
	 * @param temp temporary output file to move into place
	 * @param stamp timestamp to restore if keeping timestamps
	 * @throws IOException on any file handling error
	 */

	private void saveChanges(File file, File tilde, File target, File temp,
		long stamp) throws IOException {

		// handle backup of original file
		if (backupDir != null) {
			copyToBackupDir(file);
		}
		if (markBackup) {

			// suffix file name with tilde
			if (tilde.exists() && !tilde.delete()) {
				throw new IOException(OLD_BACKUP_ERR);
			}
			if (!file.renameTo(tilde)) {
				throw new IOException(BACKUP_FILE_ERR);
			}

		} else if (!file.delete()) {

			// just delete the original file
			throw new IOException(DELETE_ERR);
		}

		// rename temp to target name
		if (!temp.renameTo(target)) {
			throw new IOException(TEMP_RENAME_ERR);
		}
		if (keepStamp && !target.setLastModified(stamp)) {
			throw new IOException(STAMP_ERR);
		}
	}

	/**
	 * Copies a file into the backup directory tree.
	 *
	 * @param file file to copy
	 * @throws IOException on any file handling error
	 */

	private void copyToBackupDir(File file) throws IOException {

		// construct path within backup directory
		String extra = file.getCanonicalPath();
		int mark = extra.indexOf(File.separatorChar);
		if (mark >= 0) {
			extra = extra.substring(mark+1);
		}
		File backup = new File(backupDir, extra);

		// copy file to backup directory
		File backdir = backup.getParentFile();
		if (!backdir.exists() && !backdir.mkdirs()) {
			throw new IOException(BACKUP_DIR_ERR + '\n' +
				backdir.getPath());
		}
		if (backup.exists() && !backup.delete()) {
			throw new IOException(OLD_BACKUP_ERR);
		}
		byte[] buff = new byte[COPY_BUFFER_SIZE];
		InputStream is = new FileInputStream(file);
		OutputStream os = new FileOutputStream(backup);
		int bytes;
		while ((bytes = is.read(buff)) >= 0) {
			os.write(buff, 0, bytes);
		}
		is.close();
		os.close();
		backup.setLastModified(file.lastModified());
	}

	/**
	 * Checks if file or directory name directly matches a pattern. This
	 * method accepts one or more '*' wildcard characters in the pattern,
	 * calling itself recursively in order to handle multiple wildcards.
	 *
	 * @param name file or directory name
	 * @param pattern match pattern
	 * @return <code>true</code> if any pattern matched, <code>false</code>
	 * if not
	 */

	protected boolean isPathMatch(String name, String pattern) {

		// check special match cases first
		if (pattern.length() == 0) {
			return name.length() == 0;
		}
		if (pattern.charAt(0) == '*') {
			return isWildcardMatch(name, pattern);
		}

		// check for leading text before first wildcard
		int split = pattern.indexOf('*');
		if (split > 0) {

			// match leading text to start of name
			String piece = pattern.substring(0, split);
			return name.startsWith(piece) &&
				isPathMatch(name.substring(split), pattern.substring(split));
		}

		// no wildcards, need exact match
		return name.equals(pattern);
	}

	/**
	 * Checks if file or directory name matches a pattern starting with a '*'
	 * wildcard.
	 *
	 * @param name file or directory name
	 * @param pattern match pattern, first character is the wildcard
	 * @return <code>true</code> if any pattern matched, <code>false</code>
	 * if not
	 */

	private boolean isWildcardMatch(String name, String pattern) {

		// check if the wildcard is all that's left of pattern
		if (pattern.length() == 1) {
			return true;
		}

		// check if another wildcard follows next segment of text
		String rest = pattern.substring(1);
		int split = rest.indexOf('*');
		if (split <= 0) {

			// no more wildcards, need exact match to end of name
			return name.endsWith(rest);
		}

		// recurse on each match to text segment
		String piece = rest.substring(0, split);
		String after = rest.substring(split);
		int offset = -1;
		while ((offset = name.indexOf(piece, ++offset)) > 0) {
			int end = offset + piece.length();
			if (isPathMatch(name.substring(end), after)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Checks if file name matches a pattern. This works a little differently
	 * from the general path matching in that if the pattern does not include
	 * an extension both ".java" and ".javx" file extensions are matched. If
	 * the pattern includes an extension ending in '*' it is blocked from
	 * matching with a tilde final character in the file name as a special case.
	 *
	 * @param name file or directory name
	 * @param pattern match pattern
	 * @return <code>true</code> if any file modified, <code>false</code> if not
	 */

	protected boolean isNameMatch(String name, String pattern) {

		// check for extension included in pattern
		if (pattern.indexOf('.') >= 0) {

			// pattern includes extension, use as is except for tilde endings
			if (name.charAt(name.length()-1) != '~' ||
				pattern.charAt(pattern.length()-1) == '~') {
				return isPathMatch(name, pattern);
			}
			return false;
		}

		// split extension from file name
		int split = name.lastIndexOf('.');
		if (split < 0) {
			return false;
		}

		// check for valid extension with match on name
		String ext = name.substring(split+1);
		return (ext.equals("java") || ext.equals("javx")) &&
			isPathMatch(name.substring(0, split), pattern);
	}

	/**
	 * Process files matching path segment. This method matches a single step
	 * (directory specification) in a path for each call, calling itself
	 * recursively to match the complete path.
	 *
	 * @param base base directory for path match
	 * @param path file path remaining to be processed
	 */

	protected void matchPathSegment(File base, String path) {

		// find break for leading directory if any in path
		File[] files = base.listFiles();
		int split = path.indexOf('/');
		if (split < 0) {
			matchFiles(files, path);
			return;
		}

		// split off the directory and check it
		String dir = path.substring(0, split);
		String next = path.substring(split+1);
		if (dir.equals("**")) {

			// match directly against files in this directory
			matchPathSegment(base, next);

			// walk all directories in tree under this one
			for (int i = 0; i < files.length; i++) {
				if (files[i].isDirectory()) {
					matchPathSegment(files[i], path);
				}
			}

		} else {

			// try for concrete match to directory
			for (int i = 0; i < files.length; i++) {
				if (files[i].isDirectory() &&
					isPathMatch(files[i].getName(), dir)) {
					matchPathSegment(files[i], next);
				}
			}

		}
	}

	/**
	 * Process the files in a directory matching the final path segment.
	 *
	 * @param files entries of the directory
	 * @param path file name pattern to match
	 */

	private void matchFiles(File[] files, String path) {

		// match directly against files in this directory
		for (int i = 0; i < files.length; i++) {
			if (!files[i].isDirectory() &&
				isNameMatch(files[i].getName(), path)) {
				matchedCount++;
				if (processFile(files[i])) {
					modifiedCount++;
				}
			}
		}
	}

	/**
	 * Process all files matching path and print summary. The file path
	 * format is similar to Ant, supporting arbitrary directory recursion using
	 * '**' separators between '/' separators. Single '*'s may be used within
	 * names for wildcarding, but aside from the special case of the directory
	 * recursion matcher only one '*' may be used per name.<p>
	 *
	 * If an extension is
	 * not specified for the final name in the path both ".java" and ".javx"
	 * extensions are checked, but after checking for file option lines (which
	 * may change the file extension) only ".java" extensions are processed for
	 * other source options.
	 *
	 * @param path file path to be processed
	 */

	protected void processPath(String path) {

		// make sure we have something to process
		if (path.length() > 0) {

			// begin matching from root or current directory
			if (path.charAt(0) == '/') {
				matchPathSegment(new File(File.separator), path.substring(1));
			} else {
				matchPathSegment(new File("."), path);
			}

			// print summary information for path
			if (listSummary) {
				System.out.println(" matched " + matchedCount +
					" files and modified " + modifiedCount +
					" for path: " + path);
				matchedCount = 0;
				modifiedCount = 0;
			}
		}
	}

	/**
	 * Parse comma-separated token list. Parses and validates the tokens,
	 * adding them to the supplied list. errors are signalled by throwing
	 * <code>IllegalArgumentException</code>.
	 *
	 * @param list comma-separated token list to be parsed
	 * @param tokens list of tokens to add to
	 * @throws IllegalArgumentException on error in supplied list
	 */

	protected static void parseTokenList(String list, Vector<String> tokens) {

		// accumulate comma-delimited tokens from list
		while (list.length() > 0) {

			// find end for next token
			int mark = list.indexOf(',');
			String token;
			if (mark == 0) {
				throw new IllegalArgumentException("Empty token not " +
					"allowed: \"" + list + '"');
			} else if (mark > 0) {

				// split token off list
				token = list.substring(0, mark);
				list = list.substring(mark+1);

			} else {

				// use rest of list as final token
				token = list;
				list = "";
			}

			// validate the token
			for (int i = 0; i < token.length(); i++) {
				char chr = token.charAt(i);
				if ((i == 0 && !isTokenLeadChar(chr)) ||
					(i > 0 && !isTokenBodyChar(chr))) {
					throw new IllegalArgumentException("Illegal " +
						"character in token: \"" + token + '"');
				}
			}

			// add validated token to list
			tokens.add(token);
		}
	}

	/**
	 * Checks if the file option just parsed names a token that discards the
	 * whole file.
	 *
	 * @param enabled map of enabled tokens
	 * @param disabled map of disabled tokens
	 * @return <code>true</code> if the file is discarded, <code>false</code>
	 * if not
	 */

	private boolean isDiscardedFile(Hashtable<String,String> enabled,
		Hashtable<String,String> disabled) {
		return tokenInverted ?
			enabled.contains(currentToken) :
			disabled.contains(currentToken);
	}

	/**
	 * Processes standard input to standard output.
	 *
	 * @param enabled map of enabled tokens
	 * @param disabled map of disabled tokens
	 */

	private void processStandardInput(Hashtable<String,String> enabled,
		Hashtable<String,String> disabled) {
		BufferedReader in = new BufferedReader
			(new InputStreamReader(System.in));
		BufferedWriter out = new BufferedWriter
			(new OutputStreamWriter(System.out));

		// check first line for disabled token
		try {
			String line = in.readLine();
			int type = checkOptionLine(1, line);
			if (type == FILE_OPTION && isDiscardedFile(enabled, disabled)) {
				return;
			}
			processStream(in, line, out);
		} catch (IOException ex) {
			System.err.println(ex.getMessage());
		}
	}

	/**
	 * Test driver, just reads the input parameters and executes the source
	 * checks.
	 *
	 * @param argv command line arguments
	 */

	public static void main(String[] argv) {
		if (argv.length == 0) {
			System.err.println
				("\nJEnable Java source configuration processor version " +
				"0.8\nUsage: JEnable [-options] path-list\n" +
				"Options are:\n" +
				" -b   backup directory tree (base directory is next " +
				"argument)\n" +
				" -d   disabled token list (comma-separated token name list" +
				" is next argument)\n" +
				" -e   enabled token list (comma-separated token name list" +
				" is next argument)\n" +
				" -m   list modified files as they're processed\n" +
				" -p   preserve timestamp on modified files\n" +
				" -q   quiet mode, do not print file summary by path\n" +
				" -t   backup modified files in same directory with '~' " +
				"suffix\n" +
				" -v   verbose listing of all files processed (modified or " +
				"not)\n" +
				"These options may be concatenated together with a single" +
				" leading dash.\n\n" +
				"Path lists may include '*' wildcards, and may consist of " +
				"multiple paths\n" +
				"separated by ',' characters. The special directory " +
				"pattern '**' matches\n" +
				"any number of intervening directories. Any number of path " +
				"list parameters may\n" +
				"be supplied.\n");
			return;
		}

		// parse the leading command line parameters
		boolean valid = true;
		boolean keep = false;
		boolean listmod = false;
		boolean quiet = false;
		boolean tilde = false;
		boolean verbose = false;
		File backup = null;
		Vector<String> enables = new Vector<String>();
		Vector<String> disables = new Vector<String>();
		int anum = 0;
		while (anum < argv.length && argv[anum].charAt(0) == '-') {
			String arg = argv[anum++];
			int cnum = 1;
			while (cnum < arg.length()) {
				char option = Character.toLowerCase(arg.charAt(cnum++));
				switch (option) {

					case 'b':
						if (anum < argv.length) {
							try {
								backup = new File(argv[anum++]);
								if (!backup.isDirectory()) {
									System.err.println("Backup directory " +
										"path must be a directory");
								}
							} catch (SecurityException ex) {
								System.err.println("Unable to access " +
									"backup directory");
							}
						} else {
							System.err.println("Missing directory path " +
								"for -b option");
						}
						break;

					case 'd':
					case 'e':
						if (anum < argv.length) {

							// accumulate comma-delimited tokens from list
							Vector<String> tokens = (option == 'd') ?
								disables : enables;
							try {
								parseTokenList(argv[anum++], tokens);
							} catch (IllegalArgumentException ex) {
								System.err.println(ex.getMessage());
								return;
							}
							if (option == 'd') {
								disables = tokens;
							} else {
								enables = tokens;
							}

						} else {
							System.err.println("Missing token list for -" +
								option + " option");
							return;
						}
						break;

					case 'p':
						keep = true;
						break;

					case 'q':
						quiet = true;
						break;

					case 'm':
						listmod = true;
						break;

					case 't':
						tilde = true;
						break;

					case 'v':
						verbose = true;
						break;

					default:
						System.err.println("Unknown option -" + option);
						return;
				}
			}
		}

		// build hashsets of the tokens, checking for overlap
		Hashtable<String,String> enabled = new Hashtable<String,String>();
		for (int i = 0; i < enables.size(); i++) {
			String token = enables.elementAt(i);
			enabled.put(token, token);
		}
		Hashtable<String,String> disabled = new Hashtable<String,String>();
		for (int i = 0; i < disables.size(); i++) {
			String token = disables.elementAt(i);
			disabled.put(token, token);
			if (enabled.containsKey(token)) {
				System.err.println(DUAL_USE_ERR + ": " + token);
				return;
			}
		}

		// construct an instance of class
		JEnable opt = new JEnable(keep, tilde, listmod, quiet, verbose,
			backup, enabled, disabled);

		// check if we have file paths
		if (anum < argv.length) {

			// process each file path supplied
			while (anum < argv.length) {
				String arg = argv[anum++];
				int split;
				while ((split = arg.indexOf(',')) > 0) {
					String path = arg.substring(0, split);
					opt.processPath(path);
					arg = arg.substring(split+1);
				}
				opt.processPath(arg);
			}

		} else {

			// just process standard input to standard output
			opt.processStandardInput(enabled, disabled);
		}
	}
}
