package dev.aiwolfie.alpineterm;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

final class FileType {
    private static final Map<String,FileType> types=new HashMap<>();
    final int icon;
    final String label;
    private FileType(int icon,String label,String extensions){
        this.icon=icon;this.label=label;
        for(String ext:extensions.split(" "))types.put(ext,this);
    }
    static final FileType FOLDER=new FileType(R.drawable.ft_folder,"Folder","");
    static final FileType FILE=new FileType(R.drawable.ft_file,"File","");
    static {
        new FileType(R.drawable.ft_txt,"Text","txt text nfo rst notes");
        new FileType(R.drawable.ft_cpp,"C++ source","cpp cxx cc c++ cppm cu");
        new FileType(R.drawable.ft_c,"C source","c");
        new FileType(R.drawable.ft_header,"Header","h hpp hh hxx h++ inc");
        new FileType(R.drawable.ft_shell,"Shell script","sh bash zsh ash ksh fish bashrc zshrc profile bash_profile");
        new FileType(R.drawable.ft_python,"Python","py pyw pyx pyi ipynb");
        new FileType(R.drawable.ft_js,"JavaScript","js jsx cjs mjs");
        new FileType(R.drawable.ft_ts,"TypeScript","ts tsx mts cts");
        new FileType(R.drawable.ft_rust,"Rust","rs");
        new FileType(R.drawable.ft_go,"Go","go");
        new FileType(R.drawable.ft_java,"Java","java");
        new FileType(R.drawable.ft_kt,"Kotlin","kt kts");
        new FileType(R.drawable.ft_php,"PHP","php phtml");
        new FileType(R.drawable.ft_ruby,"Ruby","rb erb");
        new FileType(R.drawable.ft_lua,"Lua","lua luau");
        new FileType(R.drawable.ft_swift,"Swift","swift");
        new FileType(R.drawable.ft_code,"Source code","asm s cs dart m mm pl r scala vue zig ex exs smali gradle sol ps1");
        new FileType(R.drawable.ft_html,"HTML","htm html xhtml");
        new FileType(R.drawable.ft_css,"Stylesheet","css scss less sass");
        new FileType(R.drawable.ft_xml,"XML","xml xsl xsd");
        new FileType(R.drawable.ft_json,"JSON","json jsonl json5 geojson");
        new FileType(R.drawable.ft_yaml,"YAML","yml yaml");
        new FileType(R.drawable.ft_config,"Configuration","ini cfg conf config env toml properties rc prefs editorconfig");
        new FileType(R.drawable.ft_md,"Markdown","md markdown mdx");
        new FileType(R.drawable.ft_log,"Log","log outlog ash_history bash_history");
        new FileType(R.drawable.ft_sql,"Database","db sqlite sqlite3 sql");
        new FileType(R.drawable.ft_csv,"Delimited text","csv tsv");
        new FileType(R.drawable.ft_git,"Git","gitignore gitattributes gitmodules gitconfig patch diff");
        new FileType(R.drawable.ft_build,"Build file","mk cmake ninja");
        new FileType(R.drawable.ft_apk,"Package","apk apks xapk aab");
        new FileType(R.drawable.ft_tar,"Tar archive","tar tgz tbz2 txz");
        new FileType(R.drawable.ft_gz,"Gzip archive","gz gzip");
        new FileType(R.drawable.ft_archive,"Archive","zip 7z rar bz2 xz zst lz4 jar war deb rpm iso bz");
        new FileType(R.drawable.ft_lib,"Library","so dylib dll a lib aar");
        new FileType(R.drawable.ft_bin,"Binary","bin elf exe class dex o wasm dat pyc");
        new FileType(R.drawable.ft_png,"PNG image","png apng");
        new FileType(R.drawable.ft_jpeg,"JPEG image","jpg jpeg jfif");
        new FileType(R.drawable.ft_svg,"SVG image","svg svgz");
        new FileType(R.drawable.ft_image,"Image","webp gif bmp ico avif tiff tif heic psd raw");
        new FileType(R.drawable.ft_video,"Video","mp4 mov mkv avi webm 3gp m4v flv");
        new FileType(R.drawable.ft_audio,"Audio","mp3 flac wav m4a ogg opus aac mid wma");
        new FileType(R.drawable.ft_pdf,"PDF","pdf");
        new FileType(R.drawable.ft_doc,"Document","doc docx odt rtf ppt pptx");
        new FileType(R.drawable.ft_sheet,"Spreadsheet","xls xlsx ods");
        new FileType(R.drawable.ft_font,"Font","ttf otf woff woff2");
        new FileType(R.drawable.ft_lock,"Key or certificate","key pem p12 pfx jks crt cer pub");
    }
    static FileType of(String name,boolean folder){
        if(folder)return FOLDER;
        if(name.endsWith(".C"))return types.get("cpp");
        String n=name.toLowerCase(Locale.ROOT);
        switch(n){
            case "makefile":case "cmakelists.txt":case "dockerfile":case "apkbuild":return types.get("mk");
            case "readme":case "license":case "changelog":return types.get("txt");
        }
        if(n.contains(".tar."))return types.get("tar");
        if(n.contains(".so.")&&Character.isDigit(n.charAt(n.length()-1)))return types.get("so");
        int dot=n.lastIndexOf('.');
        return dot<0?FILE:types.getOrDefault(n.substring(dot+1),FILE);
    }
}
