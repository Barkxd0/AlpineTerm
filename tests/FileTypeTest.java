package dev.aiwolfie.alpineterm;
public class FileTypeTest {
    public static void main(String[] args){
        assert FileType.of("folder.cpp",true)==FileType.FOLDER;
        assert FileType.of("notes.TXT",false).icon==R.drawable.ft_txt;
        assert FileType.of("setup.sh",false).icon==R.drawable.ft_shell;
        assert FileType.of("main.cpp",false).icon==R.drawable.ft_cpp;
        assert FileType.of("source.C",false).icon==R.drawable.ft_cpp;
        assert FileType.of("main.c",false).icon==R.drawable.ft_c;
        assert FileType.of("test.HPP",false).icon==R.drawable.ft_header;
        assert FileType.of("libfoo.so.2",false).icon==R.drawable.ft_lib;
        assert FileType.of("package.tar.gz",false).icon==R.drawable.ft_tar;
        assert FileType.of("picture.png",false).icon==R.drawable.ft_png;
        assert FileType.of("data.unknown",false)==FileType.FILE;
        System.out.println("File type checks passed");
    }
}
