package dev.aiwolfie.alpineterm;



final class ChatChanges {
    // Bound the LCS matrix for large files. Show only the changed range on fallback.
    static String diff(String before, String after) {
        String[] a=before.isEmpty()?new String[0]:before.split("\n",-1), b=after.isEmpty()?new String[0]:after.split("\n",-1);
        int start=0, n=a.length, m=b.length;
        while(start<n && start<m && a[start].equals(b[start])) start++;
        while(n>start && m>start && a[n-1].equals(b[m-1])) { n--; m--; }
        if (n==start && m==start) return "";
        StringBuilder result=new StringBuilder();
        int i=start,j=start;
        if ((long)(n-start+1)*(m-start+1)<=500000 && n-start<5000) {
            int[][] l=new int[n-start+1][m-start+1];
            for(int x=n-1;x>=start;x--) for(int y=m-1;y>=start;y--) {
                int u=x-start,v=y-start;
                l[u][v]=a[x].equals(b[y])?1+l[u+1][v+1]:Math.max(l[u+1][v],l[u][v+1]);
            }
            while(i<n && j<m) {
                if(a[i].equals(b[j])) { result.append("  ").append(a[i++]).append('\n'); j++; }
                else if(l[i-start+1][j-start]>=l[i-start][j-start+1]) result.append("- ").append(a[i++]).append('\n');
                else result.append("+ ").append(b[j++]).append('\n');
            }
        }
        while(i<n) result.append("- ").append(a[i++]).append('\n');
        while(j<m) result.append("+ ").append(b[j++]).append('\n');
        return result.toString();
    }
    static int estimate(String text) {
        int units=0;
        for(int i=0;i<text.length();i++) units+=text.charAt(i)>255?4:1;
        return (units+3)/4;
    }
}
