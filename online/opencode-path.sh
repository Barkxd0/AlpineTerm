# Include the installation directory before the first install, even in an open login shell.
case ":${PATH}:" in
    *":$HOME/.opencode/bin:"*) ;;
    *) export PATH="$HOME/.opencode/bin:$PATH" ;;
esac
